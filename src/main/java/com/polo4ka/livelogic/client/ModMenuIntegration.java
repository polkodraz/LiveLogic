package com.polo4ka.livelogic.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory getModConfigScreenFactory() {
        return ModManagerScreen::new;
    }
}