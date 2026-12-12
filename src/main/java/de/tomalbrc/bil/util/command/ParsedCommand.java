package de.tomalbrc.bil.util.command;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import de.tomalbrc.bil.BIL;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.execution.ExecutionContext;

public class ParsedCommand {
    private final String command;
    private boolean isInvalid;

    protected ParsedCommand(String command) {
        this.command = command;
    }

    public int execute(CommandSourceStack source) {
        if (this.isInvalid) {
            return 0;
        }

        try {
            var parsed = source.getServer().getCommands().parseBox().parse(this.command, ParseContext.of(source));
            var chain = parsed.unpack();
            int[] result = {0};
            CommandResultCallback callback = (success, value) -> {
                if (success) {
                    result[0] = value;
                }
            };
            var tracked = source.withCallback(callback);
            Commands.executeCommandInContext(tracked, context -> ExecutionContext.queueInitialCommandExecution(
                    context, this.command, chain, tracked, callback
            ));
            return result[0];
        } catch (CommandSyntaxException ex) {
            BIL.LOGGER.error("Unable to parse command: {}", this.command);
            this.isInvalid = true;
        } catch (Throwable ignored) {
        }
        return 0;
    }
}
