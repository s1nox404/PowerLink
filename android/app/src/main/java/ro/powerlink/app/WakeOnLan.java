package ro.powerlink.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Locale;

final class WakeOnLan {
    static String normalize(String input) {
        String normalized = input.replace(":", "").replace("-", "").trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[0-9A-F]{12}") || normalized.equals("000000000000")
            || normalized.equals("FFFFFFFFFFFF")) {
            throw new IllegalArgumentException("Invalid PC MAC address.");
        }
        return normalized;
    }

    static byte[] magicPacket(String mac) {
        byte[] address = new byte[6];
        for (int i = 0; i < address.length; i++) {
            address[i] = (byte) Integer.parseInt(mac.substring(i * 2, i * 2 + 2), 16);
        }
        byte[] packet = new byte[102];
        Arrays.fill(packet, 0, 6, (byte) 0xff);
        for (int i = 0; i < 16; i++) {
            System.arraycopy(address, 0, packet, 6 + i * 6, 6);
        }
        return packet;
    }

    static void send(Context context, String input) throws Exception {
        byte[] packet = magicPacket(normalize(input));
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network wifi = null;
        InetAddress broadcast = InetAddress.getByName("255.255.255.255");
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                LinkProperties properties = manager.getLinkProperties(network);
                if (properties == null) continue;
                for (LinkAddress link : properties.getLinkAddresses()) {
                    if (link.getAddress() instanceof Inet4Address && link.getPrefixLength() > 0
                        && link.getPrefixLength() < 31) {
                        wifi = network;
                        byte[] bytes = link.getAddress().getAddress();
                        int hostBits = 32 - link.getPrefixLength();
                        int mask = -1 >>> (32 - hostBits);
                        int ip = ((bytes[0] & 255) << 24) | ((bytes[1] & 255) << 16)
                            | ((bytes[2] & 255) << 8) | (bytes[3] & 255);
                        int result = ip | mask;
                        broadcast = InetAddress.getByAddress(new byte[] {
                            (byte) (result >>> 24), (byte) (result >>> 16), (byte) (result >>> 8), (byte) result
                        });
                        break;
                    }
                }
            }
            if (wifi != null) break;
        }
        if (wifi == null) throw new IllegalStateException("Connect to your home Wi-Fi.");
        try (DatagramSocket socket = new DatagramSocket()) {
            wifi.bindSocket(socket);
            socket.setBroadcast(true);
            socket.send(new DatagramPacket(packet, packet.length, broadcast, 9));
        }
    }
}
