package com.manacommunity.api.common.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.jsontype.TypeSerializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.ContextualSerializer;
import com.fasterxml.jackson.databind.ser.ResolvableSerializer;
import org.hibernate.proxy.HibernateProxy;

import java.io.IOException;

/**
 * Shows a linked record that was never loaded by its id alone.
 *
 * <p>Replies are written after the database session has closed ({@code open-in-view} is off), so such a record
 * cannot be loaded then and the whole reply failed. A list worked while it was empty and broke with its first
 * record. A linked record that was loaded is written exactly as before.
 */
public class UnloadedRecordJsonModule extends SimpleModule {

    public UnloadedRecordJsonModule() {
        super("UnloadedRecordJsonModule");
        setSerializerModifier(new BeanSerializerModifier() {
            @Override
            @SuppressWarnings("unchecked")
            public JsonSerializer<?> modifySerializer(SerializationConfig config, BeanDescription description,
                                                      JsonSerializer<?> serializer) {
                return HibernateProxy.class.isAssignableFrom(description.getBeanClass())
                        ? new LinkedRecordSerializer((JsonSerializer<Object>) serializer) : serializer;
            }
        });
    }

    private static final class LinkedRecordSerializer extends JsonSerializer<Object>
            implements ContextualSerializer, ResolvableSerializer {

        private final JsonSerializer<Object> whenLoaded;

        private LinkedRecordSerializer(JsonSerializer<Object> whenLoaded) {
            this.whenLoaded = whenLoaded;
        }

        @Override
        public void serialize(Object value, JsonGenerator json, SerializerProvider provider) throws IOException {
            if (!writeIdOnly(value, json)) {
                whenLoaded.serialize(value, json, provider);
            }
        }

        @Override
        public void serializeWithType(Object value, JsonGenerator json, SerializerProvider provider,
                                      TypeSerializer types) throws IOException {
            if (!writeIdOnly(value, json)) {
                whenLoaded.serializeWithType(value, json, provider, types);
            }
        }

        private static boolean writeIdOnly(Object value, JsonGenerator json) throws IOException {
            var link = ((HibernateProxy) value).getHibernateLazyInitializer();
            if (!link.isUninitialized()) {
                return false;
            }
            json.writeStartObject();
            json.writeObjectField("id", link.getInternalIdentifier());
            json.writeEndObject();
            return true;
        }

        /** Keeps what the field itself asks for, such as {@code @JsonIgnoreProperties} on it. */
        @Override
        @SuppressWarnings("unchecked")
        public JsonSerializer<?> createContextual(SerializerProvider provider, BeanProperty property)
                throws JsonMappingException {
            JsonSerializer<?> forField = provider.handleSecondaryContextualization(whenLoaded, property);
            return forField == whenLoaded ? this : new LinkedRecordSerializer((JsonSerializer<Object>) forField);
        }

        @Override
        public void resolve(SerializerProvider provider) throws JsonMappingException {
            if (whenLoaded instanceof ResolvableSerializer resolvable) {
                resolvable.resolve(provider);
            }
        }
    }
}
