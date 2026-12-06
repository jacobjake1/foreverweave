package com.example.foreverweave.bridge;

public class RiftChatState {
    private static volatile boolean riftChatEnabled = true;

    public static boolean isRiftChatEnabled() {
        return riftChatEnabled;
    }

    public static boolean toggleRiftChat() {
        riftChatEnabled = !riftChatEnabled;
        return riftChatEnabled;
    }
}
