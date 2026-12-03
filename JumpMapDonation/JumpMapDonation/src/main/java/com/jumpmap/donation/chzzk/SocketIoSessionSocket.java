package com.jumpmap.donation.chzzk;

import io.socket.client.IO;
import io.socket.client.Socket;

import java.net.URI;
import java.util.Map;
import java.util.function.Consumer;

/** socket.io-client(1.x, Socket.IO 2.x 프로토콜)로 만든 실제 세션 소켓. */
public final class SocketIoSessionSocket implements SessionSocket {

    private volatile Socket socket;

    @Override
    public void connect(String url, Listener listener) throws ChzzkException {
        try {
            URI uri = URI.create(url);
            IO.Options opts = new IO.Options();
            opts.forceNew = true;
            opts.reconnection = false; // 세션 URL 은 1회용이라 라이브러리 자동 재연결을 쓰지 않습니다.
            opts.timeout = 10000;
            opts.transports = new String[] {"websocket"};
            String query = uri.getRawQuery();
            if (query != null) {
                opts.query = query;
            }

            Socket s = IO.socket(uri, opts);
            socket = s;
            s.on("SYSTEM", args -> dispatch(args, listener::onSystem));
            s.on("DONATION", args -> dispatch(args, listener::onDonation));
            s.on("disconnect", args -> listener.onClosed("disconnect " + describe(args)));
            s.on("connect_error", args -> listener.onClosed("connect_error " + describe(args)));
            s.on("error", args -> listener.onClosed("error " + describe(args)));
            s.connect();
        } catch (RuntimeException e) {
            throw new ChzzkException(-1, "소켓 연결을 시작하지 못했습니다: " + e.getMessage(), e);
        }
    }

    private static void dispatch(Object[] args, Consumer<Map<String, Object>> handler) {
        if (args == null || args.length == 0 || args[0] == null) {
            return;
        }
        Map<String, Object> payload;
        try {
            payload = MiniJson.parseObjectLoose(String.valueOf(args[0]));
        } catch (RuntimeException e) {
            return; // 해석할 수 없는 이벤트는 무시
        }
        if (payload != null) {
            handler.accept(payload);
        }
    }

    private static String describe(Object[] args) {
        return (args == null || args.length == 0 || args[0] == null) ? "" : String.valueOf(args[0]);
    }

    @Override
    public void close() {
        Socket s = socket;
        socket = null;
        if (s != null) {
            s.off();
            s.disconnect();
            s.close();
        }
    }
}
