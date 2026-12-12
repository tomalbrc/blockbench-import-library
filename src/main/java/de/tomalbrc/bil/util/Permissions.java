package de.tomalbrc.bil.util;

import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import java.util.function.Predicate;

public class Permissions {
    public static boolean check(ServerPlayer player, String node, int defaultCheck) {
        return me.lucko.fabric.api.permissions.v0.Permissions.check(player, node, defaultCheck);
    }

    public static Predicate<CommandSourceStack> require(Identifier node, int fallbackLevel) {
        return PermissionPredicates.require(node, PermissionLevel.byId(fallbackLevel));
    }
}
