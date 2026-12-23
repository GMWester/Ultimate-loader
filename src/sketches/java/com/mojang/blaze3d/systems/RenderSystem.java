package com.mojang.blaze3d.systems;

import org.joml.Matrix4fStack;

/** A sketch. */
public class RenderSystem {
    public static native Matrix4fStack getModelViewStack();
}
