package io.github.gmwester.ultimateloader.bridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ContactInformation;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.Person;

/** What a Fabric mod says about itself, for mods that ask. */
final class BridgeMetadata implements ModMetadata {
    private final Map<String, Object> json;

    BridgeMetadata(Map<String, Object> json) {
        this.json = json;
    }

    private String text(String key, String otherwise) {
        Object value = json.get(key);
        return value == null ? otherwise : value.toString();
    }

    private static List<?> list(Object value) {
        return value instanceof List ? (List<?>) value : value == null ? Collections.emptyList() : Collections.singletonList(value);
    }

    private static Map<?, ?> map(Object value) {
        return value instanceof Map ? (Map<?, ?>) value : Collections.emptyMap();
    }

    @Override
    public String getType() {
        return "fabric";
    }

    @Override
    public String getId() {
        return text("id", "");
    }

    @Override
    public Collection<String> getProvides() {
        List<String> ids = new ArrayList<>();
        for (Object id : list(json.get("provides"))) ids.add(id.toString());
        return ids;
    }

    @Override
    public Version getVersion() {
        try {
            return Version.parse(text("version", "0").isEmpty() ? "0" : text("version", "0"));
        } catch (VersionParsingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public ModEnvironment getEnvironment() {
        String side = text("environment", "*");
        return side.equals("client") ? ModEnvironment.CLIENT : side.equals("server") ? ModEnvironment.SERVER : ModEnvironment.UNIVERSAL;
    }

    public boolean loadsInEnvironment(EnvType type) {
        return getEnvironment().matches(type);
    }

    @Override
    public Collection<ModDependency> getDependencies() {
        return Collections.emptyList();
    }

    @Override
    public String getName() {
        return text("name", getId());
    }

    @Override
    public String getDescription() {
        return text("description", "");
    }

    private Collection<Person> people(String key) {
        List<Person> people = new ArrayList<>();
        for (Object entry : list(json.get(key))) {
            Object name = entry instanceof Map ? ((Map<?, ?>) entry).get("name") : entry;
            people.add(new Person() {
                @Override
                public String getName() {
                    return String.valueOf(name);
                }

                @Override
                public ContactInformation getContact() {
                    return ContactInformation.EMPTY;
                }
            });
        }
        return people;
    }

    @Override
    public Collection<Person> getAuthors() {
        return people("authors");
    }

    @Override
    public Collection<Person> getContributors() {
        return people("contributors");
    }

    @Override
    public ContactInformation getContact() {
        Map<String, String> contact = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map(json.get("contact")).entrySet()) contact.put(entry.getKey().toString(), String.valueOf(entry.getValue()));
        return new ContactInformation() {
            @Override
            public Optional<String> get(String key) {
                return Optional.ofNullable(contact.get(key));
            }

            @Override
            public Map<String, String> asMap() {
                return contact;
            }
        };
    }

    @Override
    public Collection<String> getLicense() {
        List<String> licenses = new ArrayList<>();
        for (Object license : list(json.get("license"))) licenses.add(license.toString());
        return licenses;
    }

    @Override
    public Optional<String> getIconPath(int size) {
        Object icon = json.get("icon");
        if (icon instanceof Map) icon = ((Map<?, ?>) icon).values().stream().findFirst().orElse(null);
        return Optional.ofNullable(icon == null ? null : icon.toString());
    }

    @Override
    public boolean containsCustomValue(String key) {
        return map(json.get("custom")).containsKey(key);
    }

    @Override
    public CustomValue getCustomValue(String key) {
        return containsCustomValue(key) ? wrap(map(json.get("custom")).get(key)) : null;
    }

    @Override
    public Map<String, CustomValue> getCustomValues() {
        Map<String, CustomValue> values = new LinkedHashMap<>();
        for (Object key : map(json.get("custom")).keySet()) values.put(key.toString(), getCustomValue(key.toString()));
        return values;
    }

    @Override
    @Deprecated
    public boolean containsCustomElement(String key) {
        return containsCustomValue(key);
    }

    /** A piece of a mod's own data. */
    private static CustomValue wrap(Object value) {
        return value instanceof Map ? new ObjectValue((Map<?, ?>) value) : value instanceof List ? new ArrayValue((List<?>) value) : new Value(value);
    }

    private static class Value implements CustomValue {
        private final Object value;

        Value(Object value) {
            this.value = value;
        }

        private <T> T as(Class<T> type) {
            if (!type.isInstance(value)) throw new ClassCastException("not a " + type.getSimpleName() + ": " + value);
            return type.cast(value);
        }

        @Override
        public CvType getType() {
            return value instanceof Map ? CvType.OBJECT : value instanceof List ? CvType.ARRAY : value instanceof Number ? CvType.NUMBER
                    : value instanceof Boolean ? CvType.BOOLEAN : value == null ? CvType.NULL : CvType.STRING;
        }

        @Override
        public CvObject getAsObject() {
            as(Map.class);
            return (CvObject) this;
        }

        @Override
        public CvArray getAsArray() {
            as(List.class);
            return (CvArray) this;
        }

        @Override
        public String getAsString() {
            return as(String.class);
        }

        @Override
        public Number getAsNumber() {
            return as(Number.class);
        }

        @Override
        public boolean getAsBoolean() {
            return as(Boolean.class);
        }
    }

    private static final class ArrayValue extends Value implements CustomValue.CvArray {
        private final List<?> items;

        ArrayValue(List<?> items) {
            super(items);
            this.items = items;
        }

        @Override
        public int size() {
            return items.size();
        }

        @Override
        public CustomValue get(int index) {
            return wrap(items.get(index));
        }

        @Override
        public Iterator<CustomValue> iterator() {
            List<CustomValue> wrapped = new ArrayList<>();
            for (Object item : items) wrapped.add(wrap(item));
            return wrapped.iterator();
        }
    }

    private static final class ObjectValue extends Value implements CustomValue.CvObject {
        private final Map<?, ?> entries;

        ObjectValue(Map<?, ?> entries) {
            super(entries);
            this.entries = entries;
        }

        @Override
        public int size() {
            return entries.size();
        }

        @Override
        public boolean containsKey(String key) {
            return entries.containsKey(key);
        }

        @Override
        public CustomValue get(String key) {
            return containsKey(key) ? wrap(entries.get(key)) : null;
        }

        @Override
        public Iterator<Map.Entry<String, CustomValue>> iterator() {
            Map<String, CustomValue> wrapped = new LinkedHashMap<>();
            for (Object key : entries.keySet()) wrapped.put(key.toString(), get(key.toString()));
            return wrapped.entrySet().iterator();
        }
    }
}
