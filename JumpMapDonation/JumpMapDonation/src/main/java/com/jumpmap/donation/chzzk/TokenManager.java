package com.jumpmap.donation.chzzk;

import java.io.IOException;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** 토큰을 보관하고, 만료가 가까우면 갱신합니다. 리프레시 토큰이 1회용이라 갱신은 한 번에 하나만 합니다. */
public final class TokenManager {

    /** 만료 5분 전부터 갱신합니다. */
    private static final long REFRESH_MARGIN_MILLIS = 5L * 60L * 1000L;

    private final ChzzkApi api;
    private final TokenStore store;
    private final Logger log;
    private final LongSupplier clock;
    private Tokens current;

    public TokenManager(ChzzkApi api, TokenStore store, Logger log, LongSupplier clock) {
        this.api = api;
        this.store = store;
        this.log = log;
        this.clock = clock;
        this.current = store.load();
    }

    public synchronized boolean hasTokens() {
        return current != null;
    }

    /** 새로 로그인해서 받은 토큰을 저장합니다. */
    public synchronized void setTokens(Tokens t) {
        this.current = t;
        persist(t);
    }

    public synchronized void clear() {
        this.current = null;
        store.delete();
    }

    /** 서버가 액세스 토큰을 거부했을 때: 다음 요청에서 강제로 갱신되도록 만료 처리합니다. */
    public synchronized void expireNow() {
        if (current != null) {
            current = new Tokens(current.accessToken, current.refreshToken, 0L);
        }
    }

    /** 유효한 액세스 토큰을 돌려줍니다. 필요하면 갱신합니다. */
    public synchronized String getValidAccessToken() throws ChzzkException {
        if (current == null) {
            throw new NeedsLoginException("저장된 로그인 정보가 없습니다. /jmchzzk login 을 실행하세요.");
        }
        if (clock.getAsLong() < current.expiresAtMillis - REFRESH_MARGIN_MILLIS) {
            return current.accessToken;
        }
        try {
            Tokens fresh = api.refresh(current.refreshToken);
            current = fresh;
            persist(fresh);
            return fresh.accessToken;
        } catch (ChzzkException e) {
            if (e.isClientError()) {
                // 리프레시 토큰이 만료/무효 -> 다시 로그인해야 합니다.
                throw new NeedsLoginException("로그인이 만료되었습니다. /jmchzzk login 을 다시 실행하세요. (" + e.getMessage() + ")");
            }
            throw e;
        }
    }

    private void persist(Tokens t) {
        try {
            store.save(t);
        } catch (IOException e) {
            log.log(Level.SEVERE, "토큰 파일을 저장하지 못했습니다 (" + store.getFile() + "). 서버를 재시작하면 다시 로그인해야 할 수 있습니다.", e);
        }
    }
}
