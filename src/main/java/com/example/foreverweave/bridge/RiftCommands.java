package com.example.foreverweave.bridge;

import com.example.foreverweave.portal.RiftPortalManager;
import com.example.foreverweave.portal.TransferHandler;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public class RiftCommands {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("rift")
                // 1. /rift chat -> toggle global cross-world Rift Chat ON/OFF
                .then(Commands.literal("chat")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            boolean enabled = RiftChatState.toggleRiftChat();
                            player.sendSystemMessage(Component.literal(
                                    enabled
                                            ? "§d[Foreverweave] §fGlobal Rift Chat is now §aENABLED§f."
                                            : "§d[Foreverweave] §fGlobal Rift Chat is now §cDISABLED§f."
                            ));
                            return 1;
                        })
                )
                // 2. /rift friend add <username> | /rift friend remove <username>
                .then(Commands.literal("friend")
                        .then(Commands.literal("add")
                                .then(Commands.argument("username", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String target = StringArgumentType.getString(ctx, "username").trim();
                                            FriendRegistry.addFriendDirect(target);
                                            RiftSessionManager.approveFriendForSession(target);
                                            player.sendSystemMessage(Component.literal("§a[Foreverweave] §fAdded §e" + target + " §fas a friend and whitelisted them!"));
                                            return 1;
                                        })
                                )
                        )
                        .then(Commands.literal("remove")
                                .then(Commands.argument("username", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String target = StringArgumentType.getString(ctx, "username").trim();
                                            FriendRegistry.removeFriend(ctx.getSource().getServer(), target);
                                            player.sendSystemMessage(Component.literal("§c[Foreverweave] §fRemoved §e" + target + " §ffrom your friends and world whitelist."));
                                            return 1;
                                        })
                                )
                        )
                )
                // 3. /rift portal <target> -> builds a Glowstone + non-spilling water Rift Portal
                .then(Commands.literal("portal")
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    RiftPortalManager.buildAetherPortal(
                                            ctx.getSource().getPlayerOrException(),
                                            StringArgumentType.getString(ctx, "target").trim()
                                    );
                                    return 1;
                                })
                        )
                )
                // 4. /rift portalremove -> removes the nearest Rift Portal (both water and 4x5 glowstone frame)
                .then(Commands.literal("portalremove")
                        .executes(ctx -> {
                            RiftPortalManager.removeNearestPortal(ctx.getSource().getPlayerOrException());
                            return 1;
                        })
                )
                // 5. /rift dial <target> -> re-binds the nearest Rift Portal to <target>
                .then(Commands.literal("dial")
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    RiftPortalManager.dialNearestPortal(
                                            ctx.getSource().getPlayerOrException(),
                                            StringArgumentType.getString(ctx, "target").trim()
                                    );
                                    return 1;
                                })
                        )
                )
                // 6. /rift accept <username> -> triggered by clicking [Accept & Open Rift] in chat
                .then(Commands.literal("accept")
                        .then(Commands.argument("username", StringArgumentType.word())
                                .executes(ctx -> {
                                    ServerPlayer host = ctx.getSource().getPlayerOrException();
                                    String target = StringArgumentType.getString(ctx, "username");
                                    FriendRegistry.acceptFriendAdd(target);
                                    RiftSessionManager.approveFriendForSession(target);
                                    PresenceRelayClient.sendToUsername(target, "APPROVE", "OK");
                                    host.sendSystemMessage(Component.literal("§a[Foreverweave] §fApproved §e" + target + " §ffor this session (Rift & Chat unlocked)!"));
                                    return 1;
                                })
                        )
                )
                // 7. /rift invite [username] -> invites a specific player (auto-adding friend) or broadcasts to all friends
                .then(Commands.literal("invite")
                        .executes(ctx -> sendShowOffInviteAll(ctx.getSource().getPlayerOrException(), "Come check out my world!"))
                        .then(Commands.argument("username", StringArgumentType.word())
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    String target = StringArgumentType.getString(ctx, "username").trim();
                                    if (!FriendRegistry.isFriend(target)) {
                                        FriendRegistry.addFriendDirect(target);
                                    }
                                    RiftSessionManager.approveFriendForSession(target);
                                    PresenceRelayClient.sendToUsername(target, "INVITE", "Come check out my world!");
                                    player.sendSystemMessage(Component.literal("§d[Foreverweave] §fAdded & sent Rift invite to §e" + target + "§f!"));
                                    return 1;
                                })
                        )
                )
                // 8. /rift visit <username> -> triggered by clicking [Join Rift] in chat
                .then(Commands.literal("visit")
                        .then(Commands.argument("username", StringArgumentType.word())
                                .executes(ctx -> jumpToTarget(
                                        ctx.getSource().getPlayerOrException(),
                                        StringArgumentType.getString(ctx, "username").trim()
                                ))
                        )
                )
                // 9. /rift <target> -> automatically adds friend and opens/requests Rift travel
                .then(Commands.argument("target", StringArgumentType.greedyString())
                        .executes(ctx -> jumpToTarget(
                                ctx.getSource().getPlayerOrException(),
                                StringArgumentType.getString(ctx, "target").trim()
                        ))
                )
        );
    }

    private static int jumpToTarget(ServerPlayer player, String target) {
        if ("home".equalsIgnoreCase(target)) {
            player.sendSystemMessage(Component.literal("§7Use §f/rifthome §7to return to your world."));
            return 1;
        }

        if ("sleep".equalsIgnoreCase(target)) {
            player.sendSystemMessage(Component.literal("§7Use §f/riftsleep §7to keep your world hosting in the background."));
            return 1;
        }

        if (target.contains(".") || target.contains(":")) {
            String[] hp = target.split(":", 2);
            int port = hp.length == 2 ? Integer.parseInt(hp[1]) : 25565;
            TransferHandler.transferPlayer(player, hp[0], port);
            return 1;
        }

        if (!FriendRegistry.isFriend(target)) {
            FriendRegistry.acceptFriendAdd(target);
        }
        RiftSessionManager.approveFriendForSession(target);

        String endpoint = PresenceRelayClient.resolveAddress(target);
        if (endpoint != null && endpoint.contains(":")) {
            String[] hp = endpoint.split(":");
            TransferHandler.transferPlayer(player, hp[0], Integer.parseInt(hp[1]));
            return 1;
        }

        PresenceRelayClient.sendToUsername(target, "REQUEST", "JOIN");
        player.sendSystemMessage(Component.literal("§6[Foreverweave] §fAdded §e" + target + " §f& sent Rift travel request..."));
        return 1;
    }

    private static int sendShowOffInviteAll(ServerPlayer player, String note) {
        String name = player.getName().getString();
        int sentCount = 0;
        for (String friend : FriendRegistry.getSavedFriends()) {
            if (!friend.equalsIgnoreCase(name)) {
                PresenceRelayClient.sendToUsername(friend, "INVITE", note);
                sentCount++;
            }
        }
        player.sendSystemMessage(Component.literal("§d[Foreverweave] §fSent clickable Rift invite to §e" + sentCount + " §ffriend(s)!"));
        return 1;
    }
}
