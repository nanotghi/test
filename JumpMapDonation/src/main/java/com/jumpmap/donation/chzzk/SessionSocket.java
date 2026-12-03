package com.jumpmap.donation.chzzk;

import java.util.Map;

/** 치지직 세션 서버(Socket.IO) 연결 하나. 테스트에서 가짜로 바꿀 수 있게 인터페이스로 둡니다. */
public interface SessionSocket {

    interface Listener {
        /** SYSTEM 이벤트 (connected / subscribed / unsubscribed / revoked). */
        void onSystem(Map<String, Object> payload);

        /** DONATION 이벤트. */
        void onDonation(Map<String, Object> payload);

        /** 연결이 끊기거나 오류가 났을 때. */
        void onClosed(String reason);
    }

    /** 연결을 시작합니다. 바로 돌아오고, 이후 소식은 listener 로 옵니다. */
    void connect(String url, Listener listener) throws ChzzkException;

    void close();
}
