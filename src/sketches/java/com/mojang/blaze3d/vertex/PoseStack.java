package com.mojang.blaze3d.vertex;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** A sketch. */
public class PoseStack {
    public native void translate(double x, double y, double z);

    public native void translate(float x, float y, float z);

    public native void scale(float x, float y, float z);

    public native void mulPose(Quaternionf rotation);

    public native void mulPose(Matrix4f matrix);

    public native void rotateAround(Quaternionf rotation, float x, float y, float z);

    public native void pushPose();

    public native void popPose();

    public native void setIdentity();

    public native Pose last();

    public native boolean clear();

    public static class Pose {
        public native Matrix4f pose();
    }
}
