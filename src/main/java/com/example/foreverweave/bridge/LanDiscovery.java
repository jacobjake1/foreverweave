package com.example.foreverweave.bridge;

import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;

public class LanDiscovery {
    private static final String GROUP = "224.0.2.61";
    private static final int PORT = 4446;
    private static MulticastSocket listener = null;

    public static void startListener(ExecutorService exec, String myUser, String myAddr) {
        exec.submit(() -> {
            try {
                listener = new MulticastSocket(null);
                listener.setReuseAddress(true);
                listener.bind(new InetSocketAddress(PORT));
                InetAddress group = InetAddress.getByName(GROUP);
                NetworkInterface lo = NetworkInterface.getByInetAddress(InetAddress.getByName("127.0.0.1"));
                if (lo != null) {
                    listener.joinGroup(new InetSocketAddress(group, PORT), lo);
                } else {
                    listener.joinGroup(group);
                }
                byte[] buf = new byte[512];
                while (listener != null && !listener.isClosed()) {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    listener.receive(pkt);
                    String[] parts = new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8).split("\\|", 4);
                    if (parts.length == 4 && "FW_WHOIS".equals(parts[0]) && !parts[1].equalsIgnoreCase(myUser)) {
                        FriendRegistry.registerPeer(parts[1], parts[2]);
                        if (parts[3].equalsIgnoreCase(myUser) && parts[2].contains(":")) {
                            String[] hp = parts[2].split(":");
                            RiftBridgeNetwork.sendPacket(hp[0], Integer.parseInt(hp[1]), "HELLO", myUser, myAddr);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    public static void stop() {
        if (listener != null && !listener.isClosed()) {
            listener.close();
            listener = null;
        }
    }

    public static void queryAndSend(ExecutorService exec, String myUser, String myAddr, String target, String type, String payload) {
        exec.submit(() -> {
            try {
                byte[] data = ("FW_WHOIS|" + myUser + "|" + myAddr + "|" + target).getBytes(StandardCharsets.UTF_8);
                InetAddress group = InetAddress.getByName(GROUP);
                try (MulticastSocket sender = new MulticastSocket()) {
                    NetworkInterface lo = NetworkInterface.getByInetAddress(InetAddress.getByName("127.0.0.1"));
                    if (lo != null) sender.setNetworkInterface(lo);
                    sender.send(new DatagramPacket(data, data.length, group, PORT));
                }
                Thread.sleep(250);
                String found = FriendRegistry.resolveAddress(target);
                if (found != null && found.contains(":")) {
                    String[] hp = found.split(":");
                    RiftBridgeNetwork.sendPacket(hp[0], Integer.parseInt(hp[1]), type, myUser, payload);
                }
            } catch (Exception ignored) {
            }
        });
    }
}
