package com.manacommunity.api.unit.web;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidDefinitionException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A request class with only a builder compiles, but the server cannot create it from what a page sends, so every
 * save on that address fails.
 */
@DisplayName("Every request body can be read from JSON")
class RequestBodiesReadableTest {

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Test
    void everyRequestBodyCanBeCreated() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> unreadable = new TreeSet<>();
        int checked = 0;
        for (var found : scanner.findCandidateComponents("com.manacommunity.api")) {
            for (Method method : Class.forName(found.getBeanClassName(), false, getClass().getClassLoader()).getDeclaredMethods()) {
                for (Parameter parameter : method.getParameters()) {
                    if (!parameter.isAnnotationPresent(RequestBody.class)) continue;
                    JavaType type = json.constructType(parameter.getParameterizedType());
                    JavaType item = type.isCollectionLikeType() ? type.getContentType() : type;
                    if (!item.getRawClass().getName().startsWith("com.manacommunity")) continue;
                    checked++;
                    try {
                        json.readValue("{}", item);
                    } catch (InvalidDefinitionException e) {
                        unreadable.add(item.getRawClass().getName());
                    } catch (Exception refusedValue) {
                        // Read, but the class itself turns an empty body down.
                    }
                }
            }
        }
        assertThat(checked).isGreaterThan(500);
        assertThat(unreadable).isEmpty();
    }
}
