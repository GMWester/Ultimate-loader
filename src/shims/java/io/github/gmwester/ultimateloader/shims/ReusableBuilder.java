package io.github.gmwester.ultimateloader.shims;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

/**
 * Until 1.20.6 one builder was used for drawing after drawing: begin, vertices, end. Since 1.21 every
 * drawing has a builder of its own. This one is used the old way and gets itself a new one each time.
 */
public final class ReusableBuilder extends BufferBuilder {
    final ByteBufferBuilder bytes;
    private VertexFormat.Mode mode = VertexFormat.Mode.QUADS;
    private VertexFormat format = DefaultVertexFormat.POSITION;
    private BufferBuilder current;
    private boolean empty;
    /** The last drawing, for mods that end one first and have it drawn later. */
    MeshData finished;

    ReusableBuilder(ByteBufferBuilder bytes) {
        super(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        this.bytes = bytes;
    }

    void begin(VertexFormat.Mode mode, VertexFormat format) {
        if (current != null) discard();
        this.mode = mode;
        this.format = format;
        current = new BufferBuilder(bytes, mode, format);
        empty = true;
    }

    boolean isBuilding() {
        return current != null;
    }

    boolean isEmpty() {
        return current == null || empty;
    }

    void discard() {
        try {
            MeshData left = build();
            if (left != null) left.close();
        } catch (IllegalStateException e) {
            bytes.clear(); // the last corner was not finished
        }
    }

    @Override
    public MeshData build() {
        BufferBuilder one = current;
        current = null;
        return one == null ? null : one.build();
    }

    /** Drawings without any corners were fine as well. */
    @Override
    public MeshData buildOrThrow() {
        MeshData mesh = build();
        if (mesh != null) return mesh;
        bytes.reserve(4);
        return new MeshData(bytes.build(), new MeshData.DrawState(format, 0, 0, mode, VertexFormat.IndexType.SHORT));
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        empty = false;
        if (current != null) current.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        if (current != null) current.setColor(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer setColor(int color) {
        if (current != null) current.setColor(color);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        if (current != null) current.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        if (current != null) current.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setOverlay(int overlay) {
        if (current != null) current.setOverlay(overlay);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        if (current != null) current.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setLight(int light) {
        if (current != null) current.setLight(light);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        if (current != null) current.setNormal(x, y, z);
        return this;
    }

    @Override
    public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float normalX, float normalY, float normalZ) {
        empty = false;
        if (current != null) current.addVertex(x, y, z, color, u, v, overlay, light, normalX, normalY, normalZ);
    }
}
