package com.jumpmap.donation.chzzk;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 치지직 후원 수신 서비스.
 * 세션 발급 -> 소켓 연결 -> (connected 를 받으면) 후원 구독 -> 후원 이벤트 전달.
 * 연결이 끊기면 새 세션으로 다시 연결합니다 (세션 URL 은 1회용이라 같은 URL 로는 재접속할 수 없습니다).
 * 이 클래스는 Bukkit 에 의존하지 않습니다. sink 는 소켓 스레드에서 호출되니, 필요하면 호출하는 쪽에서 스레드를 옮기세요.
 */
public final class ChzzkDonationService {

    public enum State { STOPPED, CONNECTING, SUBSCRIBED, RECONNECTING, NEEDS_LOGIN }

    private final ChzzkApi api;
    private final TokenManager tokens;
    private final SessionSocketFactory socketFactory;
    private final Consumer<DonationEvent> sink;
    private final Logger log;
    private final long baseDelayMillis;
    private final long maxDelayMillis;
    private final ScheduledExecutorService exec;

    private boolean running;
    private int generation;
    private int attempt;
    private SessionSocket socket;
    private ScheduledFuture<?> pending;
    private volatile State state = State.STOPPED;
    private volatile String lastError = "";
    private volatile long lastDonationAtMillis;

    public ChzzkDonationService(ChzzkApi api, TokenManager tokens, SessionSocketFactory socketFactory,
                                Consumer<DonationEvent> sink, Logger log, long baseDelayMillis, long maxDelayMillis) {
        this.api = api;
        this.tokens = tokens;
        this.socketFactory = socketFactory;
        this.sink = sink;
        this.log = log;
        this.baseDelayMillis = baseDelayMillis;
        this.maxDelayMillis = maxDelayMillis;
        this.exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "JumpMapDonation-Chzzk");
            t.setDaemon(true);
            return t;
        });
    }

    public State getState() {
        return state;
    }

    public String getLastError() {
        return lastError;
    }

    public long getLastDonationAtMillis() {
        return lastDonationAtMillis;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        attempt = 0;
        state = State.CONNECTING;
        scheduleConnect(0L);
    }

    public synchronized void stop() {
        running = false;
        generation++;
        cancelPending();
        closeSocket();
        state = State.STOPPED;
    }

    /** 서비스를 완전히 끝냅니다. 이후에는 다시 쓸 수 없습니다. */
    public void shutdown() {
        stop();
        exec.shutdownNow();
    }

    // ------------------------------------------------------------------ 연결

    private synchronized void scheduleConnect(long delayMillis) {
        if (!running) {
            return;
        }
        cancelPending();
        try {
            pending = exec.schedule(this::connectOnce, delayMillis, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            // 종료된 executor
        }
    }

    private void connectOnce() {
        final int myGen;
        synchronized (this) {
            if (!running) {
                return;
            }
            myGen = ++generation;
            closeSocket();
            state = State.CONNECTING;
        }

        try {
            String token = tokens.getValidAccessToken();
            String url = api.createUserSession(token);
            SessionSocket s = socketFactory.create();
            synchronized (this) {
                if (!running || generation != myGen) {
                    return;
                }
                socket = s;
            }
            s.connect(url, new SessionSocket.Listener() {
                @Override
                public void onSystem(Map<String, Object> payload) {
                    handleSystem(myGen, payload);
                }

                @Override
                public void onDonation(Map<String, Object> payload) {
                    handleDonation(myGen, payload);
                }

                @Override
                public void onClosed(String reason) {
                    failAndRetry(myGen, "연결이 끊겼습니다: " + reason);
                }
            });
        } catch (NeedsLoginException e) {
            needsLogin(e.getMessage());
        } catch (ChzzkException e) {
            if (e.getStatus() == 403) {
                needsLogin(permissionHelp(e));
                return;
            }
            if (e.getStatus() == 401) {
                tokens.expireNow(); // 다음 시도에서 토큰을 갱신합니다.
            }
            failAndRetry(myGen, e.getMessage());
        } catch (RuntimeException e) {
            failAndRetry(myGen, "예상치 못한 오류: " + e);
        }
    }

    private void handleSystem(int gen, Map<String, Object> payload) {
        if (!isCurrent(gen)) {
            return;
        }
        String type = MiniJson.getString(payload, "type");
        Map<String, Object> data = MiniJson.asObject(payload.get("data"));
        if (type == null) {
            return;
        }
        switch (type) {
            case "connected": {
                String key = MiniJson.getString(data, "sessionKey");
                if (key == null || key.isEmpty()) {
                    failAndRetry(gen, "세션 키를 받지 못했습니다.");
                    return;
                }
                try {
                    exec.execute(() -> subscribe(gen, key));
                } catch (RuntimeException ignored) {
                    // 종료됨
                }
                break;
            }
            case "subscribed":
                if ("DONATION".equals(MiniJson.getString(data, "eventType"))) {
                    markSubscribed(gen);
                }
                break;
            case "revoked":
                failAndRetry(gen, "서버가 구독을 취소했습니다.");
                break;
            default:
                break;
        }
    }

    private void subscribe(int gen, String sessionKey) {
        if (!isCurrent(gen)) {
            return;
        }
        try {
            String token = tokens.getValidAccessToken();
            api.subscribeDonation(token, sessionKey);
            markSubscribed(gen);
        } catch (NeedsLoginException e) {
            needsLogin(e.getMessage());
        } catch (ChzzkException e) {
            if (e.getStatus() == 403) {
                needsLogin(permissionHelp(e));
                return;
            }
            if (e.getStatus() == 401) {
                tokens.expireNow();
            }
            failAndRetry(gen, "후원 구독 실패: " + e.getMessage());
        }
    }

    private synchronized void markSubscribed(int gen) {
        if (!running || gen != generation) {
            return;
        }
        if (state != State.SUBSCRIBED) {
            log.info("치지직 후원 수신을 시작했습니다.");
        }
        state = State.SUBSCRIBED;
        attempt = 0;
        lastError = "";
    }

    private void handleDonation(int gen, Map<String, Object> payload) {
        if (!isCurrent(gen)) {
            return;
        }
        DonationEvent event = DonationEvent.fromPayload(payload);
        lastDonationAtMillis = System.currentTimeMillis();
        try {
            sink.accept(event);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "후원 이벤트를 처리하다 오류가 났습니다.", e);
        }
    }

    // ------------------------------------------------------------------ 실패 처리

    private synchronized boolean isCurrent(int gen) {
        return running && gen == generation;
    }

    private synchronized void failAndRetry(int gen, String message) {
        if (!running || gen != generation) {
            return; // 이미 정리된 연결의 늦은 소식
        }
        generation++; // 이 연결의 이후 콜백은 모두 무시
        closeSocket();
        lastError = message;
        state = State.RECONNECTING;
        long delay = Math.min(maxDelayMillis, baseDelayMillis * (1L << Math.min(attempt, 10)));
        attempt++;
        log.warning("치지직 연결 문제: " + message + " (" + (delay / 1000.0) + "초 뒤 다시 시도)");
        scheduleConnect(delay);
    }

    /** 403: 로그인한 계정/앱에 필요한 권한(스코프)이 없는 경우. 다시 시도해도 같은 결과라 재시도하지 않습니다. */
    private static String permissionHelp(ChzzkException e) {
        return e.getMessage() + " -> 개발자 센터에서 앱의 API Scopes 에 '후원 조회' 를 켜고 저장한 뒤, "
                + "이 계정을 /jmchzzk logout <이름> 후 /jmchzzk login <이름> 으로 다시 로그인하세요 "
                + "(로그인 화면에서 후원 조회 권한도 허용해야 합니다).";
    }

    private synchronized void needsLogin(String message) {
        running = false;
        generation++;
        cancelPending();
        closeSocket();
        lastError = message;
        state = State.NEEDS_LOGIN;
        log.warning("치지직 로그인이 필요합니다: " + message);
    }

    private void cancelPending() {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }

    private void closeSocket() {
        SessionSocket s = socket;
        socket = null;
        if (s != null) {
            try {
                s.close();
            } catch (RuntimeException ignored) {
                // 닫는 중 오류는 무시
            }
        }
    }
}
