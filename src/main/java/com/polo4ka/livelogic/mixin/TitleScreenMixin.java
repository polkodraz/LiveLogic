package com.polo4ka.livelogic.mixin;

import com.polo4ka.livelogic.client.QuarantineReportScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
    private static boolean shownThisSession = false;

    protected TitleScreenMixin(Component title) { super(title); }

    @Inject(method = "init", at = @At("RETURN"))
    private void checkQuarantineReport(CallbackInfo ci) {
        if (shownThisSession) return;
        try {
            Path report = FabricLoader.getInstance().getGameDir().resolve("mods").resolve("quarantine").resolve("last_report.txt");
            if (Files.exists(report) && this.minecraft != null) {
                List lines = Files.readAllLines(report, StandardCharsets.UTF_8);
                if (!lines.isEmpty()) {
                    shownThisSession = true;
                    this.minecraft.setScreen(new QuarantineReportScreen(this, lines));
                }
            }
        } catch (Exception ignored) {}
    }
}