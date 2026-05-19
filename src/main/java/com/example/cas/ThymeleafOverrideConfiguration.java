package com.example.cas;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.thymeleaf.IEngineConfiguration;
import org.thymeleaf.cache.AlwaysValidCacheEntryValidity;
import org.thymeleaf.cache.NonCacheableCacheEntryValidity;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ITemplateResolver;
import org.thymeleaf.templateresolver.TemplateResolution;
import org.thymeleaf.templateresource.ITemplateResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

@AutoConfiguration
public class ThymeleafOverrideConfiguration implements SmartInitializingSingleton {

    private final SpringTemplateEngine templateEngine;

    public ThymeleafOverrideConfiguration(SpringTemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
    }

    @Override
    public void afterSingletonsInstantiated() {
        templateEngine.addTemplateResolver(new OverrideTemplateResolver());
    }
}

final class OverrideTemplateResolver implements ITemplateResolver {

    private static final Set<String> OVERRIDDEN = Set.of("login/casLoginView");

    @Override
    public String getName() { return "CasOverrideResolver"; }

    @Override
    public Integer getOrder() { return -1; }

    @Override
    public TemplateResolution resolveTemplate(
            IEngineConfiguration config, String ownerTemplate,
            String template, Map<String, Object> attrs) {

        if (!OVERRIDDEN.contains(template)) return null;

        String classpathPath = "/templates/" + template + ".html";

        URL url = OverrideTemplateResolver.class.getResource(classpathPath);
        if (url == null) return null;

        if (!url.toString().contains("WEB-INF/classes")) return null;

        ITemplateResource resource = new ITemplateResource() {
            @Override public String getDescription() { return "cas-override:" + template; }
            @Override public String getBaseName() {
                return template.substring(template.lastIndexOf('/') + 1);
            }
            @Override public boolean exists() { return true; }
            @Override public Reader reader() throws IOException {
                InputStream is = OverrideTemplateResolver.class.getResourceAsStream(classpathPath);
                if (is == null) throw new IOException("Override resource not found: " + classpathPath);
                return new InputStreamReader(is, StandardCharsets.UTF_8);
            }
            @Override public ITemplateResource relative(String relativeLocation) { return null; }
        };

        return new TemplateResolution(resource, TemplateMode.HTML, NonCacheableCacheEntryValidity.INSTANCE);
    }
}
