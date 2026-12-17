package com.lancast.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public final class Config {
    private Config() {}
    private static final String P = "lancast_tv";

    static SharedPreferences p(Context c) { return c.getSharedPreferences(P, Context.MODE_PRIVATE); }

    public static String deviceName(Context c) {
        String s = p(c).getString("name", null);
        if (s != null && !s.isEmpty()) return s;
        String m = android.os.Build.MODEL;
        if (m == null || m.isEmpty()) m = "我的电视";
        p(c).edit().putString("name", m).apply();
        return m;
    }

    public static void setDeviceName(Context c, String n) {
        p(c).edit().putString("name", Protocol.esc(n)).apply();
    }

    /** 固定配对码，一次生成永久保存，防止局域网里别的设备乱连 */
    public static String pairCode(Context c) {
        String s = p(c).getString("code", null);
        if (s != null && s.length() == 6) return s;
        s = String.format(Locale.CHINA, "%06d", new Random().nextInt(1000000));
        p(c).edit().putString("code", s).apply();
        return s;
    }

    public static List<String[]> recent(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new String[]{o.optString("pkg"), o.optString("label")});
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static void pushRecent(Context c, String pkg, String label) {
        if (pkg == null || pkg.isEmpty()) return;
        List<String[]> old = recent(c);
        JSONArray a = new JSONArray();
        try {
            JSONObject head = new JSONObject();
            head.put("pkg", pkg); head.put("label", label);
            a.put(head);
            for (String[] s : old) {
                if (pkg.equals(s[0]) || a.length() >= 8) continue;
                JSONObject o = new JSONObject();
                o.put("pkg", s[0]); o.put("label", s[1]);
                a.put(o);
            }
            p(c).edit().putString("recent", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    /**
     * 本机 IPv4 候选，按可信度排序；第一个即显示在待机面板 / 用于 UDP 广播。
     *
     * 1.1/1.2 只认 isSiteLocalAddress()（10/8、172.16/12、192.168/16），一旦盒子
     * 用的是运营商/广电定制网段、CGNAT(100.64/10) 或以太网非私有地址，就枚举不到，
     * 再退回 WifiManager 的 DHCP（以太网盒子通常为 0）→ 显示 0.0.0.0。
     * 这里放宽为「非回环、非通配、非 169.254 链路本地的 IPv4」，再按网卡名与
     * 是否私有地址排序。参考腾讯云「Android端获取设备IP地址代码」、
     * Stack Overflow「通过以太网电缆连接时获取 Android 设备 IPv4 地址」、
     * Stack Overflow「How to get the real IP address on Android application?」。
     */
    public static List<String> localIps(Context c) {
        List<String> best = new ArrayList<>();
        List<String> mid = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        try {
            for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces(); e.hasMoreElements();) {
                NetworkInterface ni = e.nextElement();
                if (!ni.isUp() || ni.isVirtual() || ni.isLoopback()) continue;
                String n = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                boolean preferred = n.startsWith("wlan") || n.startsWith("eth")
                        || n.startsWith("en") || n.startsWith("rmnet");
                for (Enumeration<InetAddress> a = ni.getInetAddresses(); a.hasMoreElements();) {
                    InetAddress ip = a.nextElement();
                    if (!(ip instanceof Inet4Address) || ip.isLoopbackAddress()
                            || ip.isAnyLocalAddress()) continue;
                    String s = ip.getHostAddress();
                    if (s == null || s.equals("0.0.0.0") || s.startsWith("169.254.")) continue;
                    List<String> dst = (preferred && ip.isSiteLocalAddress()) ? best
                            : (preferred || ip.isSiteLocalAddress()) ? mid : rest;
                    if (!dst.contains(s)) dst.add(s);
                }
            }
        } catch (Throwable ignored) {}

        // WiFi 兜底：getDhcpInfo().ipAddress 为 0 时不能再 return "0.0.0.0"（1.2 的 bug）
        try {
            WifiManager w = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (w != null) {
                int i = w.getDhcpInfo().ipAddress;
                if (i != 0) {
                    String s = (i & 0xff) + "." + ((i >> 8) & 0xff) + "."
                            + ((i >> 16) & 0xff) + "." + ((i >> 24) & 0xff);
                    if (!best.contains(s) && !mid.contains(s) && !rest.contains(s)) best.add(s);
                }
            }
        } catch (Throwable ignored) {}

        Set<String> out = new LinkedHashSet<>();
        out.addAll(best); out.addAll(mid); out.addAll(rest);
        return new ArrayList<>(out);
    }

    public static String localIp(Context c) {
        List<String> ips = localIps(c);
        return ips.isEmpty() ? "0.0.0.0" : ips.get(0);
    }

    /** 遥控器【菜单】诊断面板用的网络信息，纯本地可读，不依赖手机是否连接。 */
    public static List<String> networkInfo(Context c) {
        List<String> out = new ArrayList<>();
        List<String> ips = localIps(c);
        out.add(ips.isEmpty() ? "⚠ 未取到 IPv4 · 检查网线/WiFi" : "本机 IP：" + ips.get(0));
        if (ips.size() > 1) {
            StringBuilder sb = new StringBuilder("其它候选：");
            for (int i = 1; i < ips.size() && i < 4; i++) {
                if (i > 1) sb.append(" / ");
                sb.append(ips.get(i));
            }
            out.add(sb.toString());
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            out.add("活动网络：" + (ni == null ? "无" : ni.getTypeName()
                    + (ni.isConnected() ? " · 已连接" : " · 未连接")));
        } catch (Throwable ignored) { out.add("活动网络：读取失败"); }
        try {
            List<String> ifaces = new ArrayList<>();
            for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces(); e.hasMoreElements();) {
                NetworkInterface ni = e.nextElement();
                if (ni.isUp() && !ni.isLoopback() && !ni.isVirtual())
                    ifaces.add(ni.getName());
            }
            Collections.sort(ifaces);
            out.add("网卡：" + (ifaces.isEmpty() ? "无" : ifaces.toString()));
        } catch (Throwable ignored) { out.add("网卡：读取失败"); }
        out.add("配对码：" + pairCode(c));
        out.add("端口：广播 " + Protocol.DISCOVERY_PORT + " · 控制 "
                + Protocol.CONTROL_PORT + " · 视频 " + Protocol.VIDEO_PORT);
        out.add("系统：Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        return out;
    }
}
