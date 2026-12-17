package com.lancast.tv;

import java.net.ServerSocket;
import java.net.Socket;

/** 码流通道：接收带长度前缀的 H.264 / AAC 帧，交给硬解码器。 */
class VideoServer {
    interface Callback {
        void onConnected();
        void onFrame(Protocol.Frame f);
        void onGone();
    }

    private final Callback cb;
    private static volatile long sFrames;
    public static long frameCount() { return sFrames; }
    private volatile boolean on;
    private ServerSocket server;
    private volatile Socket current;
    private Thread acceptThread;

    VideoServer(Callback cb) { this.cb = cb; }

    void start() {
        if (on) return;
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new java.net.InetSocketAddress(Protocol.VIDEO_PORT));
        } catch (Exception e) {
            RuntimeLog.e("VIDEO", "视频端口绑定失败: " + e);
            return;
        }
        on = true;
        acceptThread = new Thread(() -> {
            while (on) {
                try {
                    Socket s = server.accept();
                    s.setTcpNoDelay(true);
                    s.setReceiveBufferSize(256 * 1024);
                    s.setSoTimeout(15000); // 无帧 15s 即视为掉线，交给 onGone 清理
                    closeCurrent();
                    current = s;
                    cb.onConnected();
                    Protocol.Frame f;
                    while (on && (f = Protocol.readFrame(s.getInputStream())) != null) {
                        if (f.type == Protocol.T_EOS) break;
                        cb.onFrame(f);
                        long n = ++sFrames;
                        if (n == 1 || n % 200 == 0)
                            RuntimeLog.i("VIDEO", "已接收 " + n + " 帧 (最新 type=" + f.type
                                    + " len=" + (f.data == null ? 0 : f.data.length) + ")");
                    }
                    RuntimeLog.i("VIDEO", "视频流读结束 (共 " + sFrames + " 帧)");
                } catch (Exception e) {
                    RuntimeLog.w("VIDEO", "读帧异常/超时: " + e);
                } finally {
                    closeCurrent();
                    cb.onGone();
                }
            }
        }, "lancast-video");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void closeCurrent() {
        Socket s = current;
        current = null;
        if (s != null) try { s.close(); } catch (Exception ignored) {}
    }

    void stop() {
        on = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        closeCurrent();
        if (acceptThread != null) acceptThread.interrupt();
    }
}
