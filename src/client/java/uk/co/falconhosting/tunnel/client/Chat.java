package uk.co.falconhosting.tunnel.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import uk.co.falconhosting.tunnel.client.compat.Mc;

// The mod's chat messages: "[Falcon Tunnel] " in front, and links and addresses that can be clicked.
final class Chat {
	private Chat() {
	}

	// Shows a message in chat. Safe to call from any thread.
	static void say(Component message) {
		Minecraft.getInstance().execute(() -> Mc.chat(withPrefix(message)));
	}

	/**
	 * Puts "[Falcon Tunnel] " in front of a message. Built as siblings of an empty component, because a
	 * child of the prefix would take on its colour.
	 */
	static Component withPrefix(Component message) {
		Component prefix = Component.literal("[Falcon Tunnel] ").withStyle(ChatFormatting.DARK_AQUA);
		return Component.empty().append(prefix).append(message);
	}

	// Returns a URL that opens in the browser when clicked.
	static MutableComponent link(String url) {
		return Component.literal(url)
				.withStyle(style -> Mc.openUrl(style.withColor(ChatFormatting.AQUA).withUnderlined(true), url));
	}

	// Returns the address, copied when clicked.
	static MutableComponent address(String hostname) {
		Component hint = Component.translatable("falcon_tunnel.chat.click_to_copy");
		return Component.literal(hostname)
				.withStyle(style -> Mc.copy(style.withColor(ChatFormatting.AQUA).withUnderlined(true), hostname, hint));
	}
}
