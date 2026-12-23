package net.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.MeshData;

/** A sketch. */
public abstract class RenderType {
    public native void draw(MeshData mesh);
}
