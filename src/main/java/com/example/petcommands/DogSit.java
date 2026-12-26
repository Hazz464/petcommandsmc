package com.example.petcommands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DogSit implements ModInitializer {
	public static final String MOD_ID = "petcommands";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static final double DEFAULT_RADIUS = 10.0;
	private static final double MAX_GROUP_RANGE = 10000.0;
	private static final String GROUP_TAG_PREFIX = "petgroup_";

	// Auto-suggests "baby" or "adult" when pressing Tab
	private static final SuggestionProvider<CommandSourceStack> AGE_SUGGESTIONS = (context, builder) ->
		SharedSuggestionProvider.suggest(List.of("baby", "adult"), builder);

	// Auto-suggests your existing group names when pressing Tab
	private static final SuggestionProvider<CommandSourceStack> GROUP_SUGGESTIONS = (context, builder) -> {
		ServerPlayer player = context.getSource().getPlayer();
		if (player != null) {
			Set<String> groupNames = new HashSet<>();
			AABB searchBox = player.getBoundingBox().inflate(MAX_GROUP_RANGE);
			List<TamableAnimal> pets = player.level().getEntitiesOfClass(
				TamableAnimal.class,
				searchBox,
				pet -> pet.isTame() && pet.isOwnedBy(player)
			);
			for (TamableAnimal pet : pets) {
				for (String tag : pet.entityTags()) {
					if (tag.startsWith(GROUP_TAG_PREFIX)) {
						groupNames.add(tag.substring(GROUP_TAG_PREFIX.length()));
					}
				}
			}
			return SharedSuggestionProvider.suggest(groupNames, builder);
		}
		return builder.buildFuture();
	};

	@Override
	public void onInitialize() {
		LOGGER.info("Initializing Pet Commands Mod!");

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			registerCommands(dispatcher);
		});
	}

	private void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		// /sit, /sit <radius>, and /sit <radius> <baby|adult>
		dispatcher.register(Commands.literal("sit")
			.executes(context -> setPetsSitting(context.getSource(), true, DEFAULT_RADIUS, "all"))
			.then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 250.0))
				.executes(context -> setPetsSitting(
					context.getSource(),
					true,
					DoubleArgumentType.getDouble(context, "radius"),
					"all"
				))
				.then(Commands.argument("age", StringArgumentType.word())
					.suggests(AGE_SUGGESTIONS)
					.executes(context -> setPetsSitting(
						context.getSource(),
						true,
						DoubleArgumentType.getDouble(context, "radius"),
						StringArgumentType.getString(context, "age")
					))))
		);

		// /stand, /stand <radius>, and /stand <radius> <baby|adult>
		dispatcher.register(Commands.literal("stand")
			.executes(context -> setPetsSitting(context.getSource(), false, DEFAULT_RADIUS, "all"))
			.then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 250.0))
				.executes(context -> setPetsSitting(
					context.getSource(),
					false,
					DoubleArgumentType.getDouble(context, "radius"),
					"all"
				))
				.then(Commands.argument("age", StringArgumentType.word())
					.suggests(AGE_SUGGESTIONS)
					.executes(context -> setPetsSitting(
						context.getSource(),
						false,
						DoubleArgumentType.getDouble(context, "radius"),
						StringArgumentType.getString(context, "age")
					))))
		);

		// /setgroup <radius> <name>
		dispatcher.register(Commands.literal("setgroup")
			.then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 250.0))
				.then(Commands.argument("name", StringArgumentType.word())
					.executes(context -> assignPetGroup(
						context.getSource(),
						DoubleArgumentType.getDouble(context, "radius"),
						StringArgumentType.getString(context, "name")
					))))
		);

		// /sitgroup <name>
		dispatcher.register(Commands.literal("sitgroup")
			.then(Commands.argument("name", StringArgumentType.word())
				.suggests(GROUP_SUGGESTIONS)
				.executes(context -> setGroupSitting(
					context.getSource(),
					true,
					StringArgumentType.getString(context, "name")
				)))
		);

		// /standgroup <name>
		dispatcher.register(Commands.literal("standgroup")
			.then(Commands.argument("name", StringArgumentType.word())
				.suggests(GROUP_SUGGESTIONS)
				.executes(context -> setGroupSitting(
					context.getSource(),
					false,
					StringArgumentType.getString(context, "name")
				)))
		);

		// /come <name>
		dispatcher.register(Commands.literal("come")
			.then(Commands.argument("name", StringArgumentType.word())
				.suggests(GROUP_SUGGESTIONS)
				.executes(context -> callPetGroup(
					context.getSource(),
					StringArgumentType.getString(context, "name")
				)))
		);
	}

	private int setPetsSitting(CommandSourceStack source, boolean shouldSit, double radius, String ageFilter) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only players can use this command."));
			return 0;
		}

		String filter = ageFilter.toLowerCase();
		if (!filter.equals("all") && !filter.equals("baby") && !filter.equals("adult")) {
			source.sendFailure(Component.literal("Invalid age filter '" + ageFilter + "'. Use 'baby', 'adult', or leave blank."));
			return 0;
		}

		AABB searchBox = player.getBoundingBox().inflate(radius);
		List<TamableAnimal> pets = player.level().getEntitiesOfClass(
			TamableAnimal.class,
			searchBox,
			pet -> {
				if (!pet.isTame() || !pet.isOwnedBy(player)) {
					return false;
				}
				if (filter.equals("baby")) {
					return pet.isBaby();
				}
				if (filter.equals("adult")) {
					return !pet.isBaby();
				}
				return true;
			}
		);

		if (pets.isEmpty()) {
			String ageLabel = filter.equals("all") ? "tamed pets" : "tamed " + filter + " pets";
			source.sendFailure(Component.literal("No " + ageLabel + " found within " + (int) radius + " blocks."));
			return 0;
		}

		for (TamableAnimal pet : pets) {
			pet.setOrderedToSit(shouldSit);
			pet.setInSittingPose(shouldSit);
			if (shouldSit) {
				pet.getNavigation().stop();
			}
		}

		String action = shouldSit ? "sit" : "stand";
		String ageLabel = filter.equals("all") ? "pet(s)" : filter + " pet(s)";
		source.sendSuccess(() -> Component.literal("Ordered " + pets.size() + " " + ageLabel + " within " + (int) radius + " blocks to " + action + "."), false);
		return pets.size();
	}

	private int assignPetGroup(CommandSourceStack source, double radius, String groupName) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only players can use this command."));
			return 0;
		}

		AABB searchBox = player.getBoundingBox().inflate(radius);
		List<TamableAnimal> pets = player.level().getEntitiesOfClass(
			TamableAnimal.class,
			searchBox,
			pet -> pet.isTame() && pet.isOwnedBy(player)
		);

		if (pets.isEmpty()) {
			source.sendFailure(Component.literal("No tamed pets found within " + (int) radius + " blocks."));
			return 0;
		}

		String newTag = GROUP_TAG_PREFIX + groupName.toLowerCase();
		for (TamableAnimal pet : pets) {
			// Copy existing tags first so we can safely remove old group tags using removeTag()
			List<String> existingTags = new ArrayList<>(pet.entityTags());
			for (String oldTag : existingTags) {
				if (oldTag.startsWith(GROUP_TAG_PREFIX)) {
					pet.removeTag(oldTag);
				}
			}
			pet.addTag(newTag);
		}

		source.sendSuccess(() -> Component.literal("Assigned " + pets.size() + " pet(s) within " + (int) radius + " blocks to group '" + groupName + "'."), false);
		return pets.size();
	}

	private int setGroupSitting(CommandSourceStack source, boolean shouldSit, String groupName) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only players can use this command."));
			return 0;
		}

		String tag = GROUP_TAG_PREFIX + groupName.toLowerCase();
		AABB searchBox = player.getBoundingBox().inflate(MAX_GROUP_RANGE);
		List<TamableAnimal> pets = player.level().getEntitiesOfClass(
			TamableAnimal.class,
			searchBox,
			pet -> pet.isTame() && pet.isOwnedBy(player) && pet.entityTags().contains(tag)
		);

		if (pets.isEmpty()) {
			source.sendFailure(Component.literal("No loaded pets found in group '" + groupName + "'."));
			return 0;
		}

		for (TamableAnimal pet : pets) {
			pet.setOrderedToSit(shouldSit);
			pet.setInSittingPose(shouldSit);
			if (shouldSit) {
				pet.getNavigation().stop();
			}
		}

		String action = shouldSit ? "sit" : "stand";
		source.sendSuccess(() -> Component.literal("Ordered " + pets.size() + " pet(s) in group '" + groupName + "' to " + action + "."), false);
		return pets.size();
	}

	private int callPetGroup(CommandSourceStack source, String groupName) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only players can use this command."));
			return 0;
		}

		String tag = GROUP_TAG_PREFIX + groupName.toLowerCase();
		AABB searchBox = player.getBoundingBox().inflate(MAX_GROUP_RANGE);
		List<TamableAnimal> pets = player.level().getEntitiesOfClass(
			TamableAnimal.class,
			searchBox,
			pet -> pet.isTame() && pet.isOwnedBy(player) && pet.entityTags().contains(tag)
		);

		if (pets.isEmpty()) {
source.sendFailure(Component.literal("No loaded pets found in group '" + groupName + "'."));
return 0;
}
for (TamableAnimal pet : pets) {
pet.setOrderedToSit(false);
pet.setInSittingPose(false);
pet.teleportTo(player.getX(), player.getY(), player.getZ());
pet.getNavigation().stop();
}
source.sendSuccess(() -> Component.literal("Called " + pets.size() + " pet(s) from group '" + groupName + "' to you."), false);
return pets.size();
}
public static Identifier id(String path) {
return Identifier.fromNamespaceAndPath(MOD_ID, path);
}
}
