package io.github.gmwester.ultimateloader.runtime;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Methods that newer versions of Java have, for mods that run on an older one. It is copied into the mods
 * that need it. A name says which class the method belongs to, and for methods of objects the object comes first.
 */
public final class OlderJava {
    private OlderJava() {}

    // Java 19.

    public static Map<?, ?> HashMap$newHashMap(int size) {
        return new HashMap<>((int) Math.ceil(size / 0.75));
    }

    public static Set<?> HashSet$newHashSet(int size) {
        return new HashSet<>((int) Math.ceil(size / 0.75));
    }

    public static Map<?, ?> LinkedHashMap$newLinkedHashMap(int size) {
        return new LinkedHashMap<>((int) Math.ceil(size / 0.75));
    }

    public static Set<?> LinkedHashSet$newLinkedHashSet(int size) {
        return new LinkedHashSet<>((int) Math.ceil(size / 0.75));
    }

    public static long Thread$threadId(Thread self) {
        return self.getId();
    }

    public static Locale Locale$of(String language) {
        return new Locale(language);
    }

    public static Locale Locale$of(String language, String country) {
        return new Locale(language, country);
    }

    public static void ExecutorService$close(ExecutorService self) {
        self.shutdown();
        try {
            self.awaitTermination(1, TimeUnit.DAYS);
        } catch (InterruptedException e) {
            self.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // Java 21.

    public static ExecutorService Executors$newVirtualThreadPerTaskExecutor() {
        return Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task);
            thread.setDaemon(true);
            return thread;
        });
    }

    public static Object List$getFirst(List<?> self) {
        if (self.isEmpty()) throw new NoSuchElementException();
        return self.get(0);
    }

    public static Object List$getLast(List<?> self) {
        if (self.isEmpty()) throw new NoSuchElementException();
        return self.get(self.size() - 1);
    }

    public static Object List$removeFirst(List<?> self) {
        if (self.isEmpty()) throw new NoSuchElementException();
        return self.remove(0);
    }

    public static Object List$removeLast(List<?> self) {
        if (self.isEmpty()) throw new NoSuchElementException();
        return self.remove(self.size() - 1);
    }

    @SuppressWarnings("unchecked")
    public static void List$addFirst(List<?> self, Object value) {
        ((List<Object>) self).add(0, value);
    }

    @SuppressWarnings("unchecked")
    public static void List$addLast(List<?> self, Object value) {
        ((List<Object>) self).add(value);
    }

    /** A copy, where Java gives a view. */
    public static List<?> List$reversed(List<?> self) {
        List<Object> copy = new ArrayList<>(self);
        Collections.reverse(copy);
        return copy;
    }

    public static Object LinkedHashSet$getFirst(LinkedHashSet<?> self) {
        return self.iterator().next();
    }

    public static Object LinkedHashSet$getLast(LinkedHashSet<?> self) {
        return last(self);
    }

    public static Object LinkedHashSet$removeFirst(LinkedHashSet<?> self) {
        Iterator<?> all = self.iterator();
        Object first = all.next();
        all.remove();
        return first;
    }

    public static Object LinkedHashSet$removeLast(LinkedHashSet<?> self) {
        Object last = last(self);
        self.remove(last);
        return last;
    }

    public static Object Collection$getFirst(Collection<?> self) {
        return self.iterator().next();
    }

    public static Object Collection$getLast(Collection<?> self) {
        return last(self);
    }

    private static Object last(Collection<?> all) {
        Object last = null;
        if (all.isEmpty()) throw new NoSuchElementException();
        for (Object one : all) last = one;
        return last;
    }

    public static Map.Entry<?, ?> LinkedHashMap$firstEntry(LinkedHashMap<?, ?> self) {
        return self.isEmpty() ? null : self.entrySet().iterator().next();
    }

    public static Map.Entry<?, ?> LinkedHashMap$lastEntry(LinkedHashMap<?, ?> self) {
        return self.isEmpty() ? null : (Map.Entry<?, ?>) last(self.entrySet());
    }

    public static Map.Entry<?, ?> LinkedHashMap$pollFirstEntry(LinkedHashMap<?, ?> self) {
        Map.Entry<?, ?> entry = LinkedHashMap$firstEntry(self);
        if (entry != null) self.remove(entry.getKey());
        return entry;
    }

    public static Map.Entry<?, ?> LinkedHashMap$pollLastEntry(LinkedHashMap<?, ?> self) {
        Map.Entry<?, ?> entry = LinkedHashMap$lastEntry(self);
        if (entry != null) self.remove(entry.getKey());
        return entry;
    }

    public static int Math$clamp(long value, int min, int max) {
        if (min > max) throw new IllegalArgumentException(min + " > " + max);
        return (int) Math.min(max, Math.max(value, min));
    }

    public static long Math$clamp(long value, long min, long max) {
        if (min > max) throw new IllegalArgumentException(min + " > " + max);
        return Math.min(max, Math.max(value, min));
    }

    public static double Math$clamp(double value, double min, double max) {
        if (!(min <= max)) throw new IllegalArgumentException(min + " > " + max);
        return Math.min(max, Math.max(value, min));
    }

    public static float Math$clamp(float value, float min, float max) {
        if (!(min <= max)) throw new IllegalArgumentException(min + " > " + max);
        return Math.min(max, Math.max(value, min));
    }

    public static StringBuilder StringBuilder$repeat(StringBuilder self, CharSequence text, int times) {
        for (int i = 0; i < times; i++) self.append(text);
        return self;
    }

    public static StringBuilder StringBuilder$repeat(StringBuilder self, int character, int times) {
        for (int i = 0; i < times; i++) self.appendCodePoint(character);
        return self;
    }

    public static int String$indexOf(String self, int character, int from, int to) {
        int found = self.indexOf(character, from);
        return found >= 0 && found < to ? found : -1;
    }

    public static int String$indexOf(String self, String text, int from, int to) {
        int found = self.indexOf(text, from);
        return found >= 0 && found + text.length() <= to ? found : -1;
    }

    // What "switch" over types is made of since Java 21.

    public static CallSite typeSwitch(MethodHandles.Lookup caller, String name, MethodType type, Object... labels) throws ReflectiveOperationException {
        MethodHandle choose = MethodHandles.lookup().findStatic(OlderJava.class, "choose",
                MethodType.methodType(int.class, Object[].class, Object.class, int.class));
        return new ConstantCallSite(MethodHandles.insertArguments(choose, 0, (Object) labels).asType(type));
    }

    public static CallSite enumSwitch(MethodHandles.Lookup caller, String name, MethodType type, Object... labels) throws ReflectiveOperationException {
        return typeSwitch(caller, name, type, labels);
    }

    public static int choose(Object[] labels, Object value, int from) {
        if (value == null) return -1;
        for (int i = from; i < labels.length; i++) {
            Object label = labels[i];
            if (label instanceof Class) {
                if (((Class<?>) label).isInstance(value)) return i;
            } else if (value instanceof Enum && label instanceof String) {
                if (((Enum<?>) value).name().equals(label)) return i;
            } else if (label instanceof Integer && value instanceof Character) {
                if ((Integer) label == ((Character) value).charValue()) return i;
            } else if (label instanceof Integer && value instanceof Number) {
                if (((Integer) label).longValue() == ((Number) value).longValue()) return i;
            } else if (Objects.equals(label, value)) {
                return i;
            }
        }
        return labels.length;
    }
}
