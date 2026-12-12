package de.tomalbrc.bil.command;

import com.google.gson.JsonParseException;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import de.tomalbrc.bil.BIL;
import de.tomalbrc.bil.api.AnimatedEntity;
import de.tomalbrc.bil.api.AnimatedEntityHolder;
import de.tomalbrc.bil.api.VariantController;
import de.tomalbrc.bil.core.extra.ModelEntity;
import de.tomalbrc.bil.core.model.Model;
import de.tomalbrc.bil.core.model.Variant;
import de.tomalbrc.bil.file.loader.AjBlueprintLoader;
import de.tomalbrc.bil.file.loader.AjModelLoader;
import de.tomalbrc.bil.file.loader.BbModelLoader;
import de.tomalbrc.bil.util.Permissions;
import de.tomalbrc.bil.util.Utils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.HexFormat;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class ModelCommand {
    private static final String TARGETS = "targets";
    private static final String ANIMATION = "animation";

    public static ArgumentBuilder<CommandSourceStack, ?> register() {
        var builder = Commands.literal("model").requires(Permissions.require(Identifier.fromNamespaceAndPath("bil", "command.model"), 2));

        // Create model command
        builder.then(modelCreator());

        // Manipulate model command
        builder.then(Commands.argument(TARGETS, EntityArgument.entities())
                .then(scaleManipulator())
                .then(colorManipulator())
                .then(variantManipulator())
                .then(animationManipulator())
        );

        return builder;
    }

    private static int manipulateModels(CommandSourceStack source, Collection<? extends Entity> targets, Consumer<AnimatedEntityHolder> consumer) {
        int count = 0;
        for (Entity target : targets) {
            AnimatedEntityHolder holder = AnimatedEntity.getHolder(target);
            if (holder != null) {
                consumer.accept(holder);
                count++;
            }
        }

        if (count <= 0) {
            source.sendFailure(Component.literal("No models found!"));
        }

        return count;
    }

    private static int spawnModel(CommandSourceStack source, String path) throws CommandSyntaxException {
        Identifier resource = Identifier.parse(path);
        if (path.endsWith(".ajmodel")) {
            return substituteModelLoader(source, path, "ajmodel", newResource -> new AjModelLoader().loadResource(newResource));
        } else if (path.endsWith(".ajblueprint")) {
            return substituteModelLoader(source, path, "ajblueprint", newResource -> new AjBlueprintLoader().loadResource(newResource));
        }

        return spawnModel(source, () -> new BbModelLoader().loadResource(resource), path);
    }

    private static int substituteModelLoader(CommandSourceStack source, String path, String suffix, Function<Identifier, Model> function) throws CommandSyntaxException {
        var newPath = path.replace("." + suffix, "");
        var newResource = Identifier.parse(newPath);
        return spawnModel(source, () -> function.apply(newResource), newPath);
    }

    private static int spawnModel(CommandSourceStack source, Supplier<Model> supplier, String path) throws CommandSyntaxException {
        ServerLevel level = source.getLevel();
        Vec3 pos = source.getPosition();
        Vec2 rot = source.getRotation();

        try {
            Model model = supplier.get();
            ModelEntity entity = new ModelEntity(level, model);
            entity.moveOrInterpolateTo(pos, rot.y, rot.x);

            level.addFreshEntity(entity);
            source.sendSuccess(() -> Component.literal("Successfully spawned model!"), false);
        } catch (JsonParseException ex) {
            BIL.LOGGER.error("{} is not a valid model file!", path, ex);
            throw Utils.buildCommandException(ex.getMessage() + "\nCheck the server console for more information.");
        } catch (Throwable throwable) {
            throw Utils.buildCommandException("Failed to load model!\n" + throwable.getMessage());
        }

        return Command.SINGLE_SUCCESS;
    }

    private static ArgumentBuilder<CommandSourceStack, ?> modelCreator() {
        var builder = Commands.literal("create");

        builder.then(Commands.argument("model", StringArgument.greedyString())
                .executes(context -> spawnModel(
                        context.getSource(),
                        StringArgument.getString(context, "model")
                ))
        );

        return builder;
    }

    private static ArgumentBuilder<CommandSourceStack, ?> scaleManipulator() {
        var builder = Commands.literal("scale");

        builder.then(Commands.argument("scale", FloatArgument.floatArg(0.01f))
                .executes(context -> {
                    float scale = FloatArgument.getFloat(context, "scale");
                    return manipulateModels(
                            context.getSource(),
                            EntityArgument.getEntities(context, TARGETS),
                            holder -> holder.setScale(scale)
                    );
                })
        );

        return builder;
    }

    private static ArgumentBuilder<CommandSourceStack, ?> colorManipulator() {
        var builder = Commands.literal("color");

        builder.then(Commands.argument("color", StringArgument.word())
                .executes(context -> {
                    int color = convertHexCode(StringArgument.getString(context, "color"));
                    return manipulateModels(
                            context.getSource(),
                            EntityArgument.getEntities(context, TARGETS),
                            holder -> holder.setColor(color)
                    );
                })
        );

        return builder;
    }

    private static ArgumentBuilder<CommandSourceStack, ?> variantManipulator() {
        var builder = Commands.literal("variant");

        builder.then(Commands.argument("variant", StringArgument.word())
                .suggests(availableVariants())
                .executes(context -> {
                    String variant = StringArgument.getString(context, "variant");
                    return manipulateModels(
                            context.getSource(),
                            EntityArgument.getEntities(context, TARGETS),
                            holder -> {
                                VariantController controller = holder.getVariantController();
                                if (variant.equals("default")) {
                                    controller.setDefaultVariant();
                                } else {
                                    controller.setVariant(variant);
                                }
                            }
                    );
                })
        );

        return builder;
    }

    private static ArgumentBuilder<CommandSourceStack, ?> animationManipulator() {
        var builder = Commands.literal("animation");

        builder.then(Commands.argument(ANIMATION, StringArgument.word())
                .suggests(availableAnimations())
                .executes(context -> {
                    String animation = StringArgument.getString(context, ANIMATION);
                    return manipulateModels(
                            context.getSource(),
                            EntityArgument.getEntities(context, TARGETS),
                            (holder) -> holder.getAnimator().playAnimation(animation)
                    );
                })
                .then(Commands.literal("play")
                        .executes(context -> {
                            String animation = StringArgument.getString(context, ANIMATION);
                            return manipulateModels(
                                    context.getSource(),
                                    EntityArgument.getEntities(context, TARGETS),
                                    (holder) -> holder.getAnimator().playAnimation(animation)
                            );
                        })
                        .then(Commands.argument("priority", IntegerArgument.integer())
                                .executes(context -> {
                                    String animation = StringArgument.getString(context, ANIMATION);
                                    int priority = IntegerArgument.getInteger(context, "priority");
                                    return manipulateModels(
                                            context.getSource(),
                                            EntityArgument.getEntities(context, TARGETS),
                                            (holder) -> holder.getAnimator().playAnimation(animation, priority)
                                    );
                                })
                        )
                )
                .then(Commands.literal("set-frame")
                        .then(Commands.argument("frame", IntegerArgument.integer())
                                .executes(context -> {
                                    String animation = StringArgument.getString(context, ANIMATION);
                                    int frame = IntegerArgument.getInteger(context, "frame");
                                    return manipulateModels(
                                            context.getSource(),
                                            EntityArgument.getEntities(context, TARGETS),
                                            holder -> holder.getAnimator().setAnimationFrame(animation, frame)
                                    );
                                })
                        )
                )
                .then(Commands.literal("pause")
                        .executes(context -> {
                            String animation = StringArgument.getString(context, ANIMATION);
                            return manipulateModels(
                                    context.getSource(),
                                    EntityArgument.getEntities(context, TARGETS),
                                    holder -> holder.getAnimator().pauseAnimation(animation)
                            );
                        })
                )
                .then(Commands.literal("stop")
                        .executes(context -> {
                            String animation = StringArgument.getString(context, ANIMATION);
                            return manipulateModels(
                                    context.getSource(),
                                    EntityArgument.getEntities(context, TARGETS),
                                    holder -> holder.getAnimator().stopAnimation(animation)
                            );
                        })
                )
        );

        return builder;
    }

    private static SuggestionProvider<CommandSourceStack> availableAnimations() {
        return SuggestionProviders.serverOnly((server, ctx, builder) -> {
            forEachModel(ctx, model -> {
                for (String animation : model.animations().keySet()) {
                    builder.suggest(animation);
                }
            });
            return builder.buildFuture();
        });
    }

    private static SuggestionProvider<CommandSourceStack> availableVariants() {
        return SuggestionProviders.serverOnly((server, ctx, builder) -> {
            builder.suggest("default");
            forEachModel(ctx, model -> {
                for (Variant variant : model.variants().values()) {
                    builder.suggest(variant.name());
                }
            });
            return builder.buildFuture();
        });
    }

    private static void forEachModel(CommandContext<? extends SuggestionContext> ctx, Consumer<Model> consumer) throws CommandSyntaxException {
        EntitySelector selector = ctx.getArgument(TARGETS, EntitySelector.class);
        for (Entity entity : selector.findSuggestions(ctx.getSource().server(), ctx.getSource()).toList()) {
            AnimatedEntityHolder holder = AnimatedEntity.getHolder(entity);
            if (holder != null) {
                consumer.accept(holder.getModel());
            }
        }
    }

    private static int convertHexCode(String hexCode) throws CommandSyntaxException {
        try {
            return HexFormat.fromHexDigits(hexCode);
        } catch (Throwable throwable) {
            throw Utils.buildCommandException("Invalid color: " + throwable.getMessage());
        }
    }
}
