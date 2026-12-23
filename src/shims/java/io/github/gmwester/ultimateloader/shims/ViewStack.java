package io.github.gmwester.ultimateloader.shims;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** The stack for the view was one of the game's own kind until 1.20.4. This one hands every change on to the new one. */
public final class ViewStack extends PoseStack {
    private static final ViewStack VIEW = new ViewStack();

    private ViewStack() {}

    public static PoseStack get() {
        // Between two uses the game may have changed the view itself.
        if (VIEW.clear()) VIEW.last().pose().set(RenderSystem.getModelViewStack());
        return VIEW;
    }

    private void changed() {
        RenderSystem.getModelViewStack().set(last().pose());
    }

    @Override
    public void translate(double x, double y, double z) {
        super.translate(x, y, z);
        changed();
    }

    @Override
    public void translate(float x, float y, float z) {
        super.translate(x, y, z);
        changed();
    }

    @Override
    public void scale(float x, float y, float z) {
        super.scale(x, y, z);
        changed();
    }

    @Override
    public void mulPose(Quaternionf rotation) {
        super.mulPose(rotation);
        changed();
    }

    @Override
    public void mulPose(Matrix4f matrix) {
        super.mulPose(matrix);
        changed();
    }

    @Override
    public void rotateAround(Quaternionf rotation, float x, float y, float z) {
        super.rotateAround(rotation, x, y, z);
        changed();
    }

    @Override
    public void setIdentity() {
        super.setIdentity();
        changed();
    }

    @Override
    public void popPose() {
        super.popPose();
        changed();
    }
}
