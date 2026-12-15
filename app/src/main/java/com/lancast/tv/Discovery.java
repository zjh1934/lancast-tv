package com.lancast.tv;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** 双保险发现机制：UDP 广播（廉价电视盒子兼容性最好）+ NSD/mDNS */
public class Discovery {
    private final Context ctx;
    private volatile boolean on;
    private DatagramSocket sock;
    private WifiManager.MulticastLock lock;
    private Thread tx;
    private NsdManager nsd;
    private NsdManager.RegistrationListener reg;

    public Discovery(Context c) { ctx = c.getApplicationContext(); }

    public void start() {
        if (on) return;
        on = true;
        try {
            WifiManager w = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            if (w != null) {
                lock = w.createMulticastLock("lancast");
                lock.setReferenceCounted(true);
                lock.acquire();
            }
        } catch (Throwable ignored) {}
        try {
            sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.bind(new InetSocketAddress(Protocol.DISCOVERY_PORT));
            sock.setBroadcast(true);
        } catch (Exception e) { sock = null; }

        tx = new Thread(() -> {
            while (on) {
                try {
                    String ip = Config.localIp(ctx);
                    String text = Protocol.announce(Config.deviceName(ctx), ip, Config.pairCode(ctx));
                    byte[] d = text.getBytes(StandardCharsets.UTF_8);
                    DatagramPacket p = new DatagramPacket(d, d.length,
                            InetAddress.getByName("255.255.255.255"), Protocol.DISCOVERY_PORT);
                    if (sock != null) sock.send(p);
                } catch (Throwable ignored) {}
                try { Thread.sleep(2000); } catch (InterruptedException e) { break; }
            }
        }, "lancast-announce");
        tx.setDaemon(true);
        tx.start();
        registerNsd();
    }

    private void registerNsd() {
        try {
            nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
            if (nsd == null) return;
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName(Protocol.SERVICE_NAME + "-" + Config.pairCode(ctx));
            info.setServiceType(Protocol.NSD_TYPE);
            info.setPort(Protocol.CONTROL_PORT);
            reg = new NsdManager.RegistrationListener() {
                public void onServiceRegistered(NsdServiceInfo i) {}
                public void onRegistrationFailed(NsdServiceInfo i, int code) {}
                public void onServiceUnregistered(NsdServiceInfo i) {}
                public void onUnregistrationFailed(NsdServiceInfo i, int code) {}
            };
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg);
        } catch (Throwable ignored) {}
    }

    public void stop() {
        on = false;
        if (tx != null) tx.interrupt();
        if (sock != null) { try { sock.close(); } catch (Exception ignored) {} }
        sock = null;
        try { if (nsd != null && reg != null) nsd.unregisterService(reg); } catch (Throwable ignored) {}
        try { if (lock != null && lock.isHeld()) lock.release(); } catch (Throwable ignored) {}
    }
}
