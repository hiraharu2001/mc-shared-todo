package io.github.hiraharu2001.sharedtodo.mixin;

import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** ja: Realm の ID を知るために使う。接続先のアドレスは毎回変わり、名前は変更できるため、どちらも識別に使えない。 */
@Mixin(ReportingContext.class)
public interface ReportingContextAccessor {
	@Accessor("environment")
	ReportEnvironment sharedTodo$environment();
}
