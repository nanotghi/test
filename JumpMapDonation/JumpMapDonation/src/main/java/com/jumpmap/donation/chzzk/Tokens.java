package com.jumpmap.donation.chzzk;

/** OAuth 토큰 묶음. expiresAtMillis 는 액세스 토큰 만료 시각(epoch 밀리초). */
public final class Tokens {

    public final String accessToken;
    public final String refreshToken;
    public final long expiresAtMillis;

    public Tokens(String accessToken, String refreshToken, long expiresAtMillis) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.expiresAtMillis = expiresAtMillis;
    }
}
