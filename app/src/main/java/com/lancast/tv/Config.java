package com.lancast.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Random;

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

    public static String localIp(Context c) {
        try {
            for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces(); e.hasMoreElements();) {
                NetworkInterface ni = e.nextElement();
                for (Enumeration<InetAddress> a = ni.getInetAddresses(); a.hasMoreElements();) {
                    InetAddress ip = a.nextElement();
                    if (ip instanceof Inet4Address && !ip.isLoopbackAddress() && ip.isSiteLocalAddress())
                        return ip.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        try {
            WifiManager w = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (w != null) {
                int i = w.getDhcpInfo().ipAddress;
                return (i & 0xff) + "." + ((i >> 8) & 0xff) + "." + ((i >> 16) & 0xff) + "." + ((i >> 24) & 0xff);
            }
        } catch (Exception ignored) {}
        return "0.0.0.0";
    }
}
