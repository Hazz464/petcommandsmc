package com.example.petcommands;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class DogSit implements ModInitializer {
	public static final String MOD_ID = "petcommands";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Initializing Pet Commands Mod!");

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			registerCommands(dispatcher);
		});
	}

	private void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("pets")
			.then(Commands.literal("sit")
				.executes(context -> setPetsSitting(context.getSource(), true)))
			.then(Commands.literal("stand")
				.executes(context -> setPetsSitting(context.getSource(), false)))
		);
	}

	private int setPetsSitting(CommandSourceStack source, boolean shouldSit) {
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Only players can use this command."));
			return 0;
		}

		// Search a 50-block radius around the player
		AABB searchBox = player.getBoundingBox().inflate(50.0);
		List<TamableAnimal> pets = player.level().getEntitiesOfClass(
			TamableAnimal.class,
			searchBox,
			pet -> pet.isTame() && pet.isOwnedBy(player)
		);

		if (pets.isEmpty()) {
			source.sendFailure(Component.literal("No tamed pets found nearby."));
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
		source.sendSuccess(() -> Component.literal("Ordered " + pets.size() + " pet(s) to " + action + "."), false);
		return pets.size();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
