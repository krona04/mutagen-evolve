package net.krona.mutagen.fabric.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.krona.mutagen.client.screen.MutagenConfigScreen;

/** The Configure button in Mod Menu; only loaded when Mod Menu is installed. */
public final class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return MutagenConfigScreen::new;
    }
}
