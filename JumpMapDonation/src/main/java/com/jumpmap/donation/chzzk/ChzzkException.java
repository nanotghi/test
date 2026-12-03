package com.jumpmap.donation.chzzk;

/** 치지직 연동 중 생긴 오류. status 는 HTTP/API 상태 코드, 네트워크 오류 등은 -1, 해당 없으면 0. */
public class ChzzkException extends Exception {

    private final int status;

    public ChzzkException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }

    /** 4xx 계열(요청/인증 문제)인지. */
    public boolean isClientError() {
        return status >= 400 && status < 500;
    }
}
