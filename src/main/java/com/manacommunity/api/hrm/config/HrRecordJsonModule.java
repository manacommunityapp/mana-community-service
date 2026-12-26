package com.manacommunity.api.hrm.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.Serializers;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrOrganization;
import org.hibernate.Hibernate;
import org.hibernate.proxy.HibernateProxy;

import java.io.IOException;

/**
 * How HR records appear inside other HR records. An employee is shown by id, code and name only, never with
 * their contact, tax or bank details, and an organisation by id and name. A linked record that was not loaded
 * is shown by its id: replies are written after the database session has closed, so it cannot be loaded then.
 */
public class HrRecordJsonModule extends SimpleModule {

    private static final String HR_RECORDS = HrEmployee.class.getPackageName();

    public HrRecordJsonModule() {
        super("HrRecordJsonModule");
    }

    @Override
    public void setupModule(SetupContext context) {
        super.setupModule(context);
        context.addSerializers(new Serializers.Base() {
            @Override
            public JsonSerializer<?> findSerializer(SerializationConfig config, JavaType type, BeanDescription description) {
                Class<?> raw = type.getRawClass();
                boolean linked = HibernateProxy.class.isAssignableFrom(raw) && raw.getSuperclass() != null
                        && HR_RECORDS.equals(raw.getSuperclass().getPackageName());
                return linked || HrEmployee.class.isAssignableFrom(raw) || HrOrganization.class.isAssignableFrom(raw)
                        ? new LinkedRecordSerializer() : null;
            }
        });
    }

    private static final class LinkedRecordSerializer extends JsonSerializer<Object> {
        @Override
        public void serialize(Object value, JsonGenerator json, SerializerProvider provider) throws IOException {
            if (!Hibernate.isInitialized(value)) {
                json.writeStartObject();
                json.writeObjectField("id", ((HibernateProxy) value).getHibernateLazyInitializer().getInternalIdentifier());
                json.writeEndObject();
                return;
            }
            Object record = Hibernate.unproxy(value);
            if (record instanceof HrEmployee employee) {
                json.writeStartObject();
                json.writeObjectField("id", employee.getId());
                json.writeStringField("employeeCode", employee.getEmployeeCode());
                json.writeStringField("firstName", employee.getFirstName());
                json.writeStringField("lastName", employee.getLastName());
                json.writeStringField("fullName", employee.getLastName() == null
                        ? employee.getFirstName() : employee.getFirstName() + " " + employee.getLastName());
                json.writeEndObject();
            } else if (record instanceof HrOrganization organization) {
                json.writeStartObject();
                json.writeObjectField("id", organization.getId());
                json.writeStringField("organizationName", organization.getOrganizationName());
                json.writeEndObject();
            } else {
                provider.defaultSerializeValue(record, json);
            }
        }
    }
}
