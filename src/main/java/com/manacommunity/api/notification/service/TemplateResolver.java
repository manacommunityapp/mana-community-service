package com.manacommunity.api.notification.service;
import com.manacommunity.api.notification.entity.NotificationTemplate;
import com.manacommunity.api.notification.enums.NotificationChannel;
import com.manacommunity.api.notification.repository.NotificationTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
@Service
@RequiredArgsConstructor
public class TemplateResolver {
    private static final Pattern VAR_PATTERN = Pattern.compile("\\{\\{(\\w+)\\}\\}");
    private final NotificationTemplateRepository templateRepository;
    public NotificationTemplate resolve(String templateCode, NotificationChannel channel, String languageCode) {
        return templateRepository.findByTemplateCodeAndChannelAndLanguageCode(templateCode, channel, languageCode)
                .orElseGet(() -> templateRepository.findByTemplateCodeAndChannelAndLanguageCode(templateCode, channel, "en")
                        .orElse(null));
    }
    public String interpolate(String template, Map<String, String> data) {
        if (template == null || data == null) return template;
        Matcher m = VAR_PATTERN.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String replacement = data.getOrDefault(m.group(1), m.group(0));
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
