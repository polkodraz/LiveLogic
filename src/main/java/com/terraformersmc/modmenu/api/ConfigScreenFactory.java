package com.terraformersmc.modmenu.api;
import net.minecraft.client.gui.screens.Screen;
@FunctionalInterface
public interface ConfigScreenFactory {
    Screen create(Screen parent);
}