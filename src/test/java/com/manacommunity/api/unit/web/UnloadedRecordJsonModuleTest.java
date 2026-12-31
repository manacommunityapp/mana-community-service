package com.manacommunity.api.unit.web;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.common.json.UnloadedRecordJsonModule;
import org.hibernate.LazyInitializationException;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Linked records in replies")
class UnloadedRecordJsonModuleTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new UnloadedRecordJsonModule());

    static class Owner {
        public String getName() {
            return "Asha";
        }

        public String getPhone() {
            return "9000000000";
        }
    }

    /** What Hibernate puts in place of a record it has not loaded. */
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
    static class OwnerProxy extends Owner implements HibernateProxy {
        private final LazyInitializer link = mock(LazyInitializer.class);

        OwnerProxy(boolean loaded) {
            when(link.isUninitialized()).thenReturn(!loaded);
            when(link.getInternalIdentifier()).thenReturn(7L);
        }

        @Override
        public String getName() {
            if (link.isUninitialized()) throw new LazyInitializationException("no Session");
            return super.getName();
        }

        @Override
        public Object writeReplace() {
            return this;
        }

        @Override
        public LazyInitializer getHibernateLazyInitializer() {
            return link;
        }
    }

    record Pet(String name, Owner owner) {}

    record PetWithoutPhone(@JsonIgnoreProperties("phone") Owner owner) {}

    @Test
    @DisplayName("One that was not loaded is shown by its id instead of failing the reply")
    void notLoaded() throws Exception {
        assertThat(json.writeValueAsString(new Pet("Bruno", new OwnerProxy(false))))
                .isEqualTo("{\"name\":\"Bruno\",\"owner\":{\"id\":7}}");
    }

    @Test
    @DisplayName("One that was loaded, or was never a link, is written as before")
    void loaded() throws Exception {
        for (Owner owner : new Owner[]{new OwnerProxy(true), new Owner()}) {
            assertThat(json.readTree(json.writeValueAsString(new Pet("Bruno", owner))).get("owner"))
                    .isEqualTo(json.readTree("{\"name\":\"Asha\",\"phone\":\"9000000000\"}"));
        }
    }

    @Test
    @DisplayName("What the field hides stays hidden")
    void hiddenFieldsStayHidden() throws Exception {
        for (Owner owner : new Owner[]{new OwnerProxy(true), new Owner()}) {
            assertThat(json.writeValueAsString(new PetWithoutPhone(owner))).contains("Asha").doesNotContain("9000000000");
        }
    }
}
