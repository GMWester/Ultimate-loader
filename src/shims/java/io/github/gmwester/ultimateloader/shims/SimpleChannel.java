package io.github.gmwester.ultimateloader.shims;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Forge's way to send messages, on top of NeoForge's payloads. All messages of a channel share one payload type, with their number in front. */
public final class SimpleChannel {
    private static final class Message<M> {
        final int number;
        final Class<M> type;
        BiConsumer<M, FriendlyByteBuf> encoder;
        Function<FriendlyByteBuf, M> decoder;
        BiConsumer<M, Supplier<NetworkContext>> consumer;
        boolean later;

        Message(int number, Class<M> type) {
            this.number = number;
            this.type = type;
        }
    }

    /** Collects what there is to know about a message, one after the other. */
    public static final class MessageBuilder<M> {
        private final SimpleChannel channel;
        private final Message<M> message;

        MessageBuilder(SimpleChannel channel, Message<M> message) {
            this.channel = channel;
            this.message = message;
        }

        public MessageBuilder<M> encoder(BiConsumer<M, FriendlyByteBuf> encoder) {
            message.encoder = encoder;
            return this;
        }

        public MessageBuilder<M> decoder(Function<FriendlyByteBuf, M> decoder) {
            message.decoder = decoder;
            return this;
        }

        public MessageBuilder<M> consumer(BiConsumer<M, Supplier<NetworkContext>> consumer) {
            return consumerNetworkThread(consumer);
        }

        public MessageBuilder<M> consumerNetworkThread(BiConsumer<M, Supplier<NetworkContext>> consumer) {
            message.consumer = consumer;
            return this;
        }

        public MessageBuilder<M> consumerMainThread(BiConsumer<M, Supplier<NetworkContext>> consumer) {
            message.consumer = consumer;
            message.later = true;
            return this;
        }

        public MessageBuilder<M> noResponse() {
            return this;
        }

        public void add() {
            channel.add(message);
        }
    }

    private final CustomPacketPayload.Type<RawPayload> type;
    private final Map<Integer, Message<?>> byNumber = new ConcurrentHashMap<>();
    private final Map<Class<?>, Message<?>> byType = new ConcurrentHashMap<>();

    SimpleChannel(ResourceLocation name, String version) {
        type = new CustomPacketPayload.Type<>(name);
        open(new PayloadRegistrar(version == null || version.isEmpty() ? "1" : version).optional().executesOn(HandlerThread.NETWORK), type, new RawCodec(type), this::receive);
    }

    /** Since 1.21.5 the two directions have a handler each. */
    private static void open(PayloadRegistrar registrar, CustomPacketPayload.Type<RawPayload> type, RawCodec codec, IPayloadHandler<RawPayload> handler) {
        for (Method method : PayloadRegistrar.class.getMethods()) {
            if (!method.getName().equals("playBidirectional") || method.getParameterTypes().length != 4) continue;
            try {
                method.invoke(registrar, type, codec, handler, handler);
                return;
            } catch (ReflectiveOperationException e) {
                break;
            }
        }
        registrar.playBidirectional(type, codec, handler);
    }

    private <M> void add(Message<M> message) {
        byNumber.put(message.number, message);
        byType.put(message.type, message);
    }

    @SuppressWarnings("unchecked")
    private void receive(RawPayload payload, IPayloadContext context) {
        FriendlyByteBuf data = payload.read();
        Message<Object> message = (Message<Object>) byNumber.get(((ByteBuf) data).readInt());
        if (message == null || message.consumer == null || message.decoder == null) return;
        Object content = message.decoder.apply(data);
        NetworkContext known = new NetworkContext(context);
        if (message.later) context.enqueueWork(() -> message.consumer.accept(content, () -> known));
        else message.consumer.accept(content, () -> known);
    }

    @SuppressWarnings("unchecked")
    private RawPayload payload(Object content) {
        Message<Object> message = (Message<Object>) byType.get(content.getClass());
        if (message == null) throw new IllegalArgumentException("Nobody has registered " + content.getClass().getName());
        FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer(64));
        ((ByteBuf) data).writeInt(message.number);
        if (message.encoder != null) message.encoder.accept(content, data);
        return new RawPayload(type, data);
    }

    public <M> void registerMessage(int number, Class<M> type, BiConsumer<M, FriendlyByteBuf> encoder, Function<FriendlyByteBuf, M> decoder, BiConsumer<M, Supplier<NetworkContext>> consumer) {
        registerMessage(number, type, encoder, decoder, consumer, Optional.empty());
    }

    public <M> void registerMessage(int number, Class<M> type, BiConsumer<M, FriendlyByteBuf> encoder, Function<FriendlyByteBuf, M> decoder, BiConsumer<M, Supplier<NetworkContext>> consumer,
            Optional<NetworkDirection> direction) {
        messageBuilder(type, number).encoder(encoder).decoder(decoder).consumerNetworkThread(consumer).add();
    }

    public <M> MessageBuilder<M> messageBuilder(Class<M> type, int number) {
        return new MessageBuilder<>(this, new Message<>(number, type));
    }

    public <M> MessageBuilder<M> messageBuilder(Class<M> type, int number, NetworkDirection direction) {
        return messageBuilder(type, number);
    }

    public <M> void sendToServer(M message) {
        ToServer.send(payload(message));
    }

    public <M> void sendTo(M message, Connection connection, NetworkDirection direction) {
        connection.send(toVanillaPacket(message, direction));
    }

    public <M> void send(PacketTarget target, M message) {
        target.send(payload(message));
    }

    public <M> void reply(M message, NetworkContext context) {
        context.reply(payload(message));
    }

    public <M> Packet<?> toVanillaPacket(M message, NetworkDirection direction) {
        return direction == NetworkDirection.PLAY_TO_SERVER ? new ServerboundCustomPayloadPacket(payload(message)) : new ClientboundCustomPayloadPacket(payload(message));
    }

    public boolean isRemotePresent(Connection connection) {
        return true;
    }
}
