package com.lancast.tv;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

final class NetUtil {
    private NetUtil() {
    }

    /** 取本机局域网 IPv4 地址，优先 wlan / eth。取不到返回 null。 */
    static String localIp() {
        try {
            String best = null;
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress ia = addrs.nextElement();
                    if (ia instanceof Inet4Address && !ia.isLoopbackAddress()) {
                        String n = ni.getName();
                        if (n.startsWith("wlan") || n.startsWith("eth")) {
                            return ia.getHostAddress();
                        }
                        if (best == null) {
                            best = ia.getHostAddress();
                        }
                    }
                }
            }
            return best;
        } catch (Throwable t) {
            return null;
        }
    }
}
