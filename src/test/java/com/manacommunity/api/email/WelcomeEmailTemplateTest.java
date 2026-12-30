package com.manacommunity.api.email;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** New residents have a block and a flat number; the email has to render for them and for people without. */
class WelcomeEmailTemplateTest {

    private EmailTemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        renderer = new EmailTemplateRenderer(engine);
    }

    @Test
    void showsBlockAndFlat() {
        assertThat(render("B", "1204")).contains("Your Residence", ">B</span>", ">1204</span>", "\u00b7");
    }

    @Test
    void showsOnlyTheFlatWhenThereIsNoBlock() {
        assertThat(render("", "1204")).contains("Your Residence", ">1204</span>").doesNotContain("Block <span");
    }

    @Test
    void leavesTheResidenceOutForSomeoneWithoutAHome() {
        assertThat(render(null, null)).contains("Asha").doesNotContain("Your Residence");
    }

    private String render(String block, String flatNo) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("recipientName", "Asha");
        vars.put("communityName", "Test Society");
        vars.put("actionUrl", "https://example.test");
        vars.put("block", block);
        vars.put("flatNo", flatNo);
        return renderer.render(EmailTemplate.WELCOME, vars);
    }
}
