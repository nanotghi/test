package com.jumpmap.donation.chzzk;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * 여러 스트리머 계정을 한꺼번에 관리합니다. 계정마다 토큰·후원 수신 연결이 따로이고,
 * 어느 계정의 후원이든 sink(계정 이름, 후원)로 전달됩니다. Bukkit 에 의존하지 않습니다.
 *
 * 로그인은 두 가지로 끝낼 수 있습니다.
 *  1) 로그인하는 사람이 이 PC 브라우저를 쓰면: 로컬 콜백 서버가 코드를 자동으로 받습니다.
 *  2) 다른 PC에서 로그인하면: 로그인 후 주소창의 주소를 복사해 completeLoginFromInput 으로 넘깁니다.
 */
public final class ChzzkHub {

    /** 설정값. 호출할 때마다 읽으므로 config 가 바뀌어도 반영됩니다. */
    public interface Settings {
        String defaultClientId();

        String defaultClientSecret();

        /** 계정마다 앱을 따로 만든 경우: 이름 -> {clientId, clientSecret}. 없으면 빈 맵. */
        Map<String, String[]> accountCredentials();

        String apiBase();

        String authorizeUrl();

        String redirectUri();

        boolean autoStart();
    }

    public static final class AccountInfo {
        public final String name;
        public final ChzzkDonationService.State state;
        public final boolean loggedIn;
        public final String lastError;
        public final long lastDonationAtMillis;

        AccountInfo(String name, ChzzkDonationService.State state, boolean loggedIn, String lastError, long lastDonationAtMillis) {
            this.name = name;
            this.state = state;
            this.loggedIn = loggedIn;
            this.lastError = lastError;
            this.lastDonationAtMillis = lastDonationAtMillis;
        }
    }

    /** 진행 중인 로그인. result 는 로그인이 끝나면(어느 방식이든) 계정 이름으로 완료됩니다. */
    public static final class Login {
        public final String url;
        public final CompletableFuture<String> result;
        /** 이 PC에서 자동으로 받는 기능을 못 켰을 때의 이유 (붙여넣기 방식은 그대로 가능). 정상이면 null. */
        public final String localCallbackError;

        Login(String url, CompletableFuture<String> result, String localCallbackError) {
            this.url = url;
            this.result = result;
            this.localCallbackError = localCallbackError;
        }
    }

    private static final class Account {
        final String name;
        final String clientId;
        final ChzzkApi api;
        final TokenManager tokens;
        final ChzzkDonationService service;

        Account(String name, String clientId, ChzzkApi api, TokenManager tokens, ChzzkDonationService service) {
            this.name = name;
            this.clientId = clientId;
            this.api = api;
            this.tokens = tokens;
            this.service = service;
        }
    }

    private static final class Pending {
        final String state;
        final long expiresAtMillis;
        final CompletableFuture<String> result = new CompletableFuture<>();
        OAuthCallbackServer server;

        Pending(String state, long expiresAtMillis) {
            this.state = state;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    private static final long LOGIN_TTL_MILLIS = 15L * 60L * 1000L;
    private static final Pattern NAME = Pattern.compile("^[0-9A-Za-z\\uAC00-\\uD7A3_-]{1,20}$");

    private final Settings settings;
    private final Path accountsDir;
    private final Path legacyTokenFile;
    private final SessionSocketFactory socketFactory;
    private final BiConsumer<String, DonationEvent> sink;
    private final Logger log;
    private final LongSupplier clock;
    private final long baseDelayMillis;
    private final long maxDelayMillis;
    private final SecureRandom random = new SecureRandom();

    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Map<String, Pending> pending = new HashMap<>();
    private OAuthCallbackServer localServer;

    public ChzzkHub(Settings settings, Path accountsDir, Path legacyTokenFile, SessionSocketFactory socketFactory,
                    BiConsumer<String, DonationEvent> sink, Logger log, LongSupplier clock,
                    long baseDelayMillis, long maxDelayMillis) {
        this.settings = settings;
        this.accountsDir = accountsDir;
        this.legacyTokenFile = legacyTokenFile;
        this.socketFactory = socketFactory;
        this.sink = sink;
        this.log = log;
        this.clock = clock;
        this.baseDelayMillis = baseDelayMillis;
        this.maxDelayMillis = maxDelayMillis;
    }

    public static boolean isValidName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    // ------------------------------------------------------------------ 시작/종료

    /** 저장된 계정과 설정된 계정을 찾아 준비하고, 로그인 정보가 있으면 후원 수신을 시작합니다. */
    public synchronized void init() {
        shutdown();
        migrateLegacyToken();

        Set<String> names = new LinkedHashSet<>(settings.accountCredentials().keySet());
        Set<String> fromFiles = new TreeSet<>();
        if (Files.isDirectory(accountsDir)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(accountsDir, "*.json")) {
                for (Path p : ds) {
                    String file = p.getFileName().toString();
                    fromFiles.add(URLDecoder.decode(file.substring(0, file.length() - ".json".length()), StandardCharsets.UTF_8));
                }
            } catch (IOException e) {
                log.warning("계정 폴더를 읽지 못했습니다: " + e.getMessage());
            }
        }
        names.addAll(fromFiles);

        for (String name : names) {
            if (!isValidName(name)) {
                log.warning("치지직 계정 이름이 올바르지 않아 건너뜁니다: " + name + " (한글/영문/숫자/_/- , 20자 이하)");
                continue;
            }
            try {
                Account acc = ensureAccount(name);
                if (acc.tokens.hasTokens()) {
                    if (settings.autoStart()) {
                        acc.service.start();
                    }
                } else {
                    log.info("치지직 계정 '" + name + "': 로그인이 필요합니다. /jmchzzk login " + name);
                }
            } catch (ChzzkException e) {
                log.warning("치지직 계정 '" + name + "' 을(를) 준비하지 못했습니다: " + e.getMessage());
            }
        }
    }

    public synchronized void shutdown() {
        for (Map.Entry<String, Pending> e : pending.entrySet()) {
            e.getValue().result.completeExceptionally(new ChzzkException(0, "종료되었습니다.", null));
        }
        pending.clear();
        closeLocalServer();
        for (Account a : accounts.values()) {
            a.service.shutdown();
        }
        accounts.clear();
    }

    private void migrateLegacyToken() {
        if (legacyTokenFile == null || !Files.isRegularFile(legacyTokenFile)) {
            return;
        }
        try {
            Files.createDirectories(accountsDir);
            Path target = accountsDir.resolve(fileFor("기본"));
            if (!Files.exists(target)) {
                Files.move(legacyTokenFile, target);
                log.info("이전 버전의 로그인 정보를 계정 '기본' 으로 옮겼습니다.");
            }
        } catch (IOException e) {
            log.warning("이전 로그인 정보를 옮기지 못했습니다: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 계정 조회/조작

    public synchronized List<AccountInfo> status() {
        List<AccountInfo> list = new ArrayList<>();
        for (Account a : accounts.values()) {
            list.add(new AccountInfo(a.name, a.service.getState(), a.tokens.hasTokens(),
                    a.service.getLastError(), a.service.getLastDonationAtMillis()));
        }
        return list;
    }

    /** name 이 null 이면 로그인 정보가 있는 모든 계정. 시작한 계정 이름들을 돌려줍니다. */
    public synchronized List<String> start(String name) throws ChzzkException {
        List<String> started = new ArrayList<>();
        for (Account a : select(name)) {
            if (a.tokens.hasTokens()) {
                a.service.start();
                started.add(a.name);
            } else if (name != null) {
                throw new ChzzkException(0, "'" + a.name + "' 은(는) 로그인이 필요합니다. /jmchzzk login " + a.name, null);
            }
        }
        return started;
    }

    public synchronized List<String> stop(String name) throws ChzzkException {
        List<String> stopped = new ArrayList<>();
        for (Account a : select(name)) {
            a.service.stop();
            stopped.add(a.name);
        }
        return stopped;
    }

    /** 계정의 로그인 정보를 지우고 목록에서 뺍니다. */
    public synchronized void logout(String name) throws ChzzkException {
        Account a = accounts.remove(name);
        if (a == null) {
            throw new ChzzkException(0, "그런 계정이 없습니다: " + name, null);
        }
        Pending p = pending.remove(name);
        if (p != null) {
            p.result.completeExceptionally(new ChzzkException(0, "로그아웃되었습니다.", null));
        }
        a.service.shutdown();
        a.tokens.clear();
    }

    private List<Account> select(String name) throws ChzzkException {
        List<Account> list = new ArrayList<>();
        if (name == null) {
            list.addAll(accounts.values());
        } else {
            Account a = accounts.get(name);
            if (a == null) {
                throw new ChzzkException(0, "그런 계정이 없습니다: " + name + " (/jmchzzk status 로 목록 확인)", null);
            }
            list.add(a);
        }
        return list;
    }

    // ------------------------------------------------------------------ 로그인

    /** 로그인을 시작하고, 브라우저에서 열 주소를 돌려줍니다. 계정이 없으면 새로 만듭니다. */
    public synchronized Login beginLogin(String name) throws ChzzkException {
        if (!isValidName(name)) {
            throw new ChzzkException(0, "계정 이름은 한글/영문/숫자/_/- 로 20자 이하여야 합니다: " + name, null);
        }
        String redirect = settings.redirectUri() == null ? "" : settings.redirectUri().trim();
        URI uri;
        try {
            uri = URI.create(redirect);
        } catch (IllegalArgumentException e) {
            throw new ChzzkException(0, "chzzk.redirect-uri 형식이 올바르지 않습니다: " + redirect, e);
        }
        String host = uri.getHost();
        if (host == null || !(host.equals("localhost") || host.equals("127.0.0.1"))) {
            throw new ChzzkException(0, "chzzk.redirect-uri 는 localhost 또는 127.0.0.1 주소여야 합니다.", null);
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 80;
        String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();

        Account acc = ensureAccount(name);

        Pending old = pending.remove(name);
        if (old != null) {
            old.result.completeExceptionally(new ChzzkException(0, "새 로그인 요청으로 대체되었습니다.", null));
        }
        closeLocalServer(); // 다른 로그인이 쓰던 자동 수신은 닫습니다 (그쪽은 주소 붙여넣기로 끝낼 수 있습니다).

        Pending p = new Pending(newState(), clock.getAsLong() + LOGIN_TTL_MILLIS);
        pending.put(name, p);

        String localError = null;
        try {
            OAuthCallbackServer server = new OAuthCallbackServer(port, path, p.state);
            CompletableFuture<String> codeFuture = server.start();
            p.server = server;
            localServer = server;
            codeFuture.orTimeout(LOGIN_TTL_MILLIS, TimeUnit.MILLISECONDS).whenCompleteAsync((code, err) -> {
                synchronized (ChzzkHub.this) {
                    if (localServer == server) {
                        localServer = null;
                    }
                }
                server.close();
                if (err == null) {
                    try {
                        completeLogin(name, code, p.state);
                    } catch (ChzzkException ignored) {
                        // 실패는 p.result 로 이미 전달됨
                    }
                } else {
                    Throwable cause = (err instanceof CompletionException && err.getCause() != null) ? err.getCause() : err;
                    synchronized (ChzzkHub.this) {
                        if (pending.get(name) == p && !(cause instanceof TimeoutException) && isLoginDenied(cause)) {
                            pending.remove(name);
                            p.result.completeExceptionally(cause);
                        }
                    }
                }
            });
        } catch (IOException e) {
            localError = "이 PC에서 자동으로 받을 수 없습니다 (포트 " + port + " 사용 중일 수 있음): " + e.getMessage();
        }

        // 일정 시간이 지나면 대기 중인 로그인은 포기 처리
        p.result.orTimeout(LOGIN_TTL_MILLIS, TimeUnit.MILLISECONDS).whenComplete((v, e) -> {
            if (e != null) {
                synchronized (ChzzkHub.this) {
                    if (pending.get(name) == p) {
                        pending.remove(name);
                    }
                }
            }
        });

        String url = settings.authorizeUrl()
                + "?clientId=" + enc(acc.clientId)
                + "&redirectUri=" + enc(redirect)
                + "&state=" + enc(p.state);
        return new Login(url, p.result, localError);
    }

    private static boolean isLoginDenied(Throwable cause) {
        return cause instanceof ChzzkException && cause.getMessage() != null && cause.getMessage().contains("거절");
    }

    /**
     * 다른 PC에서 로그인한 뒤 복사해 온 주소(또는 code 값)로 로그인을 마칩니다.
     * 주소에 state 가 있으면 방금 만든 로그인 요청과 같은지 확인합니다.
     */
    public void completeLoginFromInput(String name, String input) throws ChzzkException {
        String text = input == null ? "" : input.trim();
        if (text.isEmpty()) {
            throw new ChzzkException(0, "로그인 후 주소창에 뜬 주소를 붙여 넣으세요.", null);
        }
        String code;
        String state = null;
        int q = text.indexOf('?');
        if (q >= 0) {
            String query = text.substring(q + 1);
            int hash = query.indexOf('#');
            if (hash >= 0) {
                query = query.substring(0, hash);
            }
            Map<String, String> params = OAuthCallbackServer.parseQuery(query);
            if (params.containsKey("error")) {
                throw new ChzzkException(0, "치지직 로그인이 거절되었습니다: " + params.get("error"), null);
            }
            code = params.get("code");
            state = params.get("state");
        } else {
            code = text;
        }
        if (code == null || code.isEmpty()) {
            throw new ChzzkException(0, "주소에서 code 값을 찾지 못했습니다. 로그인 후 주소창의 전체 주소를 복사했는지 확인하세요.", null);
        }
        completeLogin(name, code, state);
    }

    /** 코드를 토큰으로 바꾸고 후원 수신을 시작합니다. stateOrNull 이 있으면 대기 중인 요청과 일치해야 합니다. */
    private void completeLogin(String name, String code, String stateOrNull) throws ChzzkException {
        Pending p;
        Account acc;
        synchronized (this) {
            p = pending.get(name);
            if (p == null || clock.getAsLong() > p.expiresAtMillis) {
                pending.remove(name);
                throw new ChzzkException(0, "진행 중인 '" + name + "' 로그인이 없거나 시간이 지났습니다. /jmchzzk login " + name + " 을 다시 실행하세요.", null);
            }
            if (stateOrNull != null && !stateOrNull.equals(p.state)) {
                throw new ChzzkException(0, "주소의 state 값이 이 로그인 요청과 다릅니다. 방금 받은 로그인 주소로 다시 로그인하세요.", null);
            }
            acc = accounts.get(name);
            if (acc == null) {
                throw new ChzzkException(0, "그런 계정이 없습니다: " + name, null);
            }
            pending.remove(name);
            if (p.server != null) {
                if (localServer == p.server) {
                    localServer = null;
                }
                p.server.close();
            }
        }
        try {
            Tokens t = acc.api.exchangeCode(code, p.state);
            acc.tokens.setTokens(t);
            acc.service.start();
            p.result.complete(name);
        } catch (ChzzkException e) {
            p.result.completeExceptionally(e);
            throw e;
        }
    }

    // ------------------------------------------------------------------ 내부

    /** 호출하는 쪽에서 synchronized 여야 합니다. */
    private Account ensureAccount(String name) throws ChzzkException {
        Account existing = accounts.get(name);
        if (existing != null) {
            return existing;
        }
        String[] cred = settings.accountCredentials().get(name);
        String id = cred != null ? cred[0] : settings.defaultClientId();
        String secret = cred != null ? cred[1] : settings.defaultClientSecret();
        if (id == null || id.trim().isEmpty() || secret == null || secret.trim().isEmpty()) {
            throw new ChzzkException(0, "chzzk.client-id / client-secret 이 비어 있습니다 (계정 '" + name + "').", null);
        }
        id = id.trim();
        secret = secret.trim();
        ChzzkApi api = new ChzzkApi(settings.apiBase(), id, secret, clock);
        TokenStore store = new TokenStore(accountsDir.resolve(fileFor(name)));
        TokenManager tokens = new TokenManager(api, store, log, clock);
        ChzzkDonationService service = new ChzzkDonationService(api, tokens, socketFactory,
                event -> sink.accept(name, event), log, baseDelayMillis, maxDelayMillis);
        Account acc = new Account(name, id, api, tokens, service);
        accounts.put(name, acc);
        return acc;
    }

    private void closeLocalServer() {
        if (localServer != null) {
            localServer.close();
            localServer = null;
        }
    }

    private String newState() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 계정 이름을 파일 이름으로. 한글 등은 퍼센트 인코딩해서, 운영체제/로케일과 상관없이 안전하게 저장합니다. */
    static String fileFor(String name) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8) + ".json";
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
