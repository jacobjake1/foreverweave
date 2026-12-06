package com.example.foreverweave.client;

import com.example.foreverweave.client.mixin.MinecraftClientAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class HeadlessHostWindow {
    private static volatile boolean sleepingInBackground = false;
    private static volatile ServerSocket controlSocket = null;
    private static volatile Process helperProcess = null;
    private static int savedFpsLimit = 120;

    public static boolean isSleepingInBackground() {
        return sleepingInBackground;
    }

    public static void enterSleepMode(Minecraft client) {
        if (sleepingInBackground) return;

        IntegratedServer localServer = client.getSingleplayerServer();
        if (localServer == null || BackgroundHostManager.isAwayFromHome()) {
            if (client.player != null) {
                client.player.sendSystemMessage(Component.literal("§c[Foreverweave] You can only use /riftsleep while inside your own home world!"));
            }
            return;
        }

        String worldName = localServer.getWorldData().getLevelName();
        String playerName = client.getUser().getName();

        BackgroundHostManager.detachToBackground(localServer);
        BackgroundHostManager.setDetaching(true);
        ForeverweaveClient.setTransferringOut(true);
        sleepingInBackground = true;

        ((MinecraftClientAccessor) (Object) client).foreverweave$setSingleplayerServer(null);

        if (client.level != null) {
            client.level.disconnect(Component.literal("Entering Background Host Mode"));
        }
        client.disconnectWithProgressScreen();
        BackgroundHostManager.setDetaching(false);

        savedFpsLimit = client.options.framerateLimit().get();
        client.options.framerateLimit().set(5);

        client.execute(() -> hideOrMinimizeMinecraftWindow(client));
        startStandaloneHelperWindow(client, worldName, playerName);
    }

    private static void hideOrMinimizeMinecraftWindow(Minecraft client) {
        long windowHandle = client.getWindow().handle();
        invokeGlfwWindowMethod("glfwIconifyWindow", windowHandle);
        invokeGlfwWindowMethod("glfwHideWindow", windowHandle);
    }

    private static void restoreMinecraftWindow(Minecraft client) {
        long windowHandle = client.getWindow().handle();
        invokeGlfwWindowMethod("glfwShowWindow", windowHandle);
        invokeGlfwWindowMethod("glfwRestoreWindow", windowHandle);
        invokeGlfwWindowMethod("glfwFocusWindow", windowHandle);
    }

    private static void startStandaloneHelperWindow(Minecraft client, String worldName, String playerName) {
        Thread t = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(0)) {
                controlSocket = server;
                int port = server.getLocalPort();

                Path tempDir = Files.createTempDirectory("foreverweave_host_ui");
                Path javaFile = tempDir.resolve("ForeverweaveHostTray.java");
                Files.writeString(javaFile, buildHelperSource(), StandardCharsets.UTF_8);

                String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
                ProcessBuilder pb = new ProcessBuilder(
                        javaBin,
                        "-Djava.awt.headless=false",
                        "-Dsun.java2d.vulkan=false",
                        javaFile.toAbsolutePath().toString(),
                        String.valueOf(port),
                        worldName,
                        playerName
                );
                pb.inheritIO();
                helperProcess = pb.start();

                Socket conn = server.accept();
                try (BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String cmd = in.readLine();
                    if ("STOP".equalsIgnoreCase(cmd)) {
                        stopAndQuitGame(client);
                    } else {
                        wakeUpAndReopen(client);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
                wakeUpAndReopen(client);
            }
        }, "Foreverweave-HeadlessUI");
        t.setDaemon(true);
        t.start();
    }

    public static void wakeUpAndReopen(Minecraft client) {
        if (!sleepingInBackground) return;
        sleepingInBackground = false;
        cleanupHelper();

        client.execute(() -> {
            client.options.framerateLimit().set(savedFpsLimit);
            restoreMinecraftWindow(client);
            BackgroundHostManager.returnToBackgroundWorld(client);
        });
    }

    public static void stopAndQuitGame(Minecraft client) {
        sleepingInBackground = false;
        cleanupHelper();

        client.execute(() -> {
            client.options.framerateLimit().set(savedFpsLimit);
            BackgroundHostManager.shutdownBackgroundServer();
            client.stop();
        });
    }

    private static void cleanupHelper() {
        try {
            if (controlSocket != null && !controlSocket.isClosed()) controlSocket.close();
        } catch (Exception ignored) {
        }
        controlSocket = null;
        if (helperProcess != null && helperProcess.isAlive()) {
            helperProcess.destroy();
        }
        helperProcess = null;
    }

    private static void invokeGlfwWindowMethod(String methodName, long windowHandle) {
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            Class<?> glfwClass = Class.forName("org.lwjgl.glfw.GLFW", true, cl);
            Method m = glfwClass.getMethod(methodName, long.class);
            m.setAccessible(true);
            m.invoke(null, windowHandle);
        } catch (Exception ignored) {
        }
    }

    private static String buildHelperSource() {
        return """
                import javax.swing.*;
                import java.awt.*;
                import java.awt.event.*;
                import java.io.*;
                import java.net.*;
                import java.nio.charset.StandardCharsets;

                public class ForeverweaveHostTray {
                    public static void main(String[] args) {
                        int port = Integer.parseInt(args[0]);
                        String worldName = args.length > 1 ? args[1] : "Forever World";
                        String playerName = args.length > 2 ? args[2] : "Host";

                        SwingUtilities.invokeLater(() -> {
                            JFrame frame = new JFrame("Foreverweave Host");
                            frame.setAlwaysOnTop(true);
                            frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
                            frame.setSize(340, 175);
                            frame.setLocationRelativeTo(null);
                            frame.setResizable(false);

                            JPanel root = new JPanel();
                            root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
                            root.setBackground(new Color(22, 20, 32));
                            root.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));

                            JLabel title = new JLabel("Foreverweave — World Hosting Live");
                            title.setForeground(new Color(216, 150, 255));
                            title.setFont(new Font("SansSerif", Font.BOLD, 14));
                            title.setAlignmentX(Component.CENTER_ALIGNMENT);

                            JLabel sub = new JLabel("World: " + worldName + " (" + playerName + ")");
                            sub.setForeground(new Color(200, 200, 215));
                            sub.setFont(new Font("SansSerif", Font.PLAIN, 12));
                            sub.setAlignmentX(Component.CENTER_ALIGNMENT);

                            JButton wakeBtn = new JButton("Wake Up & Reopen Minecraft");
                            wakeBtn.setBackground(new Color(115, 65, 190));
                            wakeBtn.setForeground(Color.WHITE);
                            wakeBtn.setFocusPainted(false);
                            wakeBtn.setFont(new Font("SansSerif", Font.BOLD, 12));
                            wakeBtn.setMaximumSize(new Dimension(250, 32));
                            wakeBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
                            wakeBtn.addActionListener(e -> sendAndExit(port, "WAKE", frame));

                            JButton stopBtn = new JButton("Save & Quit Game");
                            stopBtn.setBackground(new Color(62, 58, 74));
                            stopBtn.setForeground(new Color(235, 185, 185));
                            stopBtn.setFocusPainted(false);
                            stopBtn.setFont(new Font("SansSerif", Font.PLAIN, 11));
                            stopBtn.setMaximumSize(new Dimension(250, 28));
                            stopBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
                            stopBtn.addActionListener(e -> sendAndExit(port, "STOP", frame));

                            frame.addWindowListener(new WindowAdapter() {
                                @Override
                                public void windowClosing(WindowEvent e) {
                                    sendAndExit(port, "WAKE", frame);
                                }
                            });

                            root.add(title);
                            root.add(Box.createRigidArea(new Dimension(0, 6)));
                            root.add(sub);
                            root.add(Box.createRigidArea(new Dimension(0, 14)));
                            root.add(wakeBtn);
                            root.add(Box.createRigidArea(new Dimension(0, 8)));
                            root.add(stopBtn);

                            frame.setContentPane(root);
                            frame.setVisible(true);
                        });
                    }

                    private static void sendAndExit(int port, String cmd, JFrame frame) {
                        try (Socket s = new Socket("127.0.0.1", port);
                             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {
                            out.println(cmd);
                        } catch (Exception ignored) {
                        }
                        frame.dispose();
                        System.exit(0);
                    }
                }
                """;
    }
}
