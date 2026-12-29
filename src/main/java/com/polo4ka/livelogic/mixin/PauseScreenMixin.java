package com.polo4ka.livelogic.mixin;

import com.polo4ka.livelogic.client.ModManagerScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    protected PauseScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("RETURN"))
    private void addLiveLogicButton(CallbackInfo ci) {
        this.addRenderableWidget(
            Button.builder(Component.literal(com.polo4ka.livelogic.Lang.tr("\u00a7bLiveLogic: \u041c\u043e\u0434\u044b", "\u00a7bLiveLogic: Mods")), btn -> {
                if (this.minecraft != null) {
                    this.minecraft.setScreen(new ModManagerScreen(this));
                }
            })
            .bounds(this.width - 115, 10, 105, 20)
            .build()
        );
    }
}