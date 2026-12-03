package com.jumpmap.donation.chzzk;

/** 저장된 토큰이 없거나 갱신할 수 없어 다시 로그인해야 할 때. */
public final class NeedsLoginException extends ChzzkException {

    public NeedsLoginException(String message) {
        super(0, message, null);
    }
}
