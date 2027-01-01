package dev.engine_room.flywheel.api.event;

import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game event bus when the level renderer reloads.
 */
public final class ReloadLevelRendererEvent extends Event {
    private final ClientLevel level;

    public ReloadLevelRendererEvent(ClientLevel level) {
        this.level = level;
    }

    public ClientLevel level() {
        return level;
    }
}
