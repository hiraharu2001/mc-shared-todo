package io.github.hiraharu2001.sharedtodo.gametest.mixin;

import java.util.UUID;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** ja: オフラインの試験では発言に署名が付かず、バニラは署名のない発言をフィルターに通さない。 */
@Mixin(MessageArgument.class)
abstract class MessageArgumentMixin {
	@Redirect(method = "filterPlainText", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/PlayerChatMessage;hasSignatureFrom(Ljava/util/UUID;)Z"))
	private static boolean sharedTodo$filterUnsigned(PlayerChatMessage message, UUID player) {
		return true;
	}
}
