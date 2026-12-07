package com.manacommunity.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Controller;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two controller methods claiming one address stop the whole server from starting, and no controller or service
 * test sees it. This applies Spring's own rule to every controller the production profile would load.
 */
class UniqueRequestMappingTest {

    private static final class Probe extends RequestMappingHandlerMapping {
        RequestMappingInfo info(Method method, Class<?> type) {
            return getMappingForMethod(method, type);
        }
    }

    @Test
    @DisplayName("no two controller methods claim the same address")
    void addressesAreUnique() throws Exception {
        Probe probe = new Probe();
        probe.setApplicationContext(new StaticApplicationContext());
        probe.afterPropertiesSet();

        StandardEnvironment production = new StandardEnvironment();
        production.setActiveProfiles("prod");
        ClassPathScanningCandidateComponentProvider scan =
                new ClassPathScanningCandidateComponentProvider(false, production);
        scan.addIncludeFilter(new AnnotationTypeFilter(Controller.class));

        Map<RequestMappingInfo, String> claimed = new HashMap<>();
        List<String> clashes = new ArrayList<>();
        int controllers = 0;
        for (BeanDefinition definition : scan.findCandidateComponents("com.manacommunity")) {
            Class<?> type = Class.forName(definition.getBeanClassName(), false, getClass().getClassLoader());
            if (type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
                continue;
            }
            controllers++;
            for (Method method : MethodIntrospector.selectMethods(type, (ReflectionUtils.MethodFilter) m ->
                    AnnotatedElementUtils.hasAnnotation(m, RequestMapping.class))) {
                RequestMappingInfo info = probe.info(method, type);
                if (info == null) continue;
                String here = type.getSimpleName() + "#" + method.getName();
                String there = claimed.putIfAbsent(info, here);
                if (there != null) clashes.add(info + " claimed by " + there + " and " + here);
            }
        }

        assertThat(controllers).isGreaterThan(100);
        assertThat(clashes).isEmpty();
    }
}
