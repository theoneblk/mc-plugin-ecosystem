package dev.example.ecosystem.world;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.block.BlockEvent;

/** Fired before plant health changes the ground. Protection plugins can cancel it. */
public final class GroundCoverChangeEvent extends BlockEvent implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Material newType;
    private boolean cancelled;

    GroundCoverChangeEvent(Block block, Material newType) {
        super(block);
        this.newType = newType;
    }

    /** What the block is about to become. */
    public Material getNewType() {
        return newType;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
