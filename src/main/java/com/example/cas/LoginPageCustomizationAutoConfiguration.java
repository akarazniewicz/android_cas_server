package com.example.cas;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

@AutoConfiguration
public class LoginPageCustomizationAutoConfiguration {

    @Bean
    public FilterRegistrationBean<LoginPageFilter> loginPageFilter() {
        FilterRegistrationBean<LoginPageFilter> reg = new FilterRegistrationBean<>();
        reg.setFilter(new LoginPageFilter());
        reg.addUrlPatterns("/login", "/login/*");
        reg.setName("loginPageFilter");
        reg.setOrder(Ordered.LOWEST_PRECEDENCE);
        return reg;
    }
}

final class LoginPageFilter implements Filter {

    private static final String BRANDING =
        "<div class=\"assistance-branding\">" +
        "<p class=\"assistance-title\">Assistance</p>" +
        "<p class=\"assistance-subtitle\">Konsola Kierowcy</p>" +
        "</div>";

    private static final String KOMPASS =
        "<div class=\"kompass-hint\">" +
        "<p>Zarejestruj się w <strong>Kompass</strong></p>" +
        "</div>";

    private static final String CSS_LINK =
        "<link rel=\"stylesheet\" href=\"/css/custom.css\"/>";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpReq = (HttpServletRequest) request;
        HttpServletResponse httpResp = (HttpServletResponse) response;

        // Only post-process GET requests that render the login form
        if (!"GET".equalsIgnoreCase(httpReq.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        CapturingResponseWrapper capture = new CapturingResponseWrapper(httpResp);
        chain.doFilter(request, capture);

        String contentType = capture.getContentType();
        if (contentType != null && contentType.contains("text/html")) {
            String html = capture.getCapturedContent();
            html = inject(html);
            byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
            httpResp.setContentType("text/html; charset=UTF-8");
            httpResp.setContentLength(bytes.length);
            httpResp.getOutputStream().write(bytes);
        } else {
            // Not HTML — flush captured bytes as-is
            byte[] bytes = capture.getRawBytes();
            if (bytes.length > 0) {
                httpResp.getOutputStream().write(bytes);
            }
        }
    }

    private String inject(String html) {
        // 1. CSS link before </head>
        if (!html.contains("custom.css")) {
            html = html.replace("</head>", CSS_LINK + "\n</head>");
        }

        // 2. Branding after the opening <section id="loginForm" ...> tag
        int sectionIdx = html.indexOf("id=\"loginForm\"");
        if (sectionIdx >= 0) {
            int tagClose = html.indexOf('>', sectionIdx) + 1;
            html = html.substring(0, tagClose) + "\n" + BRANDING + "\n" + html.substring(tagClose);
        }

        // 3. Kompass hint after the last </form> (the credential form, not provider discovery)
        int lastForm = html.lastIndexOf("</form>");
        if (lastForm >= 0) {
            int after = lastForm + "</form>".length();
            html = html.substring(0, after) + "\n" + KOMPASS + "\n" + html.substring(after);
        }

        return html;
    }
}

final class CapturingResponseWrapper extends HttpServletResponseWrapper {

    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream(16 * 1024);
    private PrintWriter writer;
    private String charset = "UTF-8";

    private final ServletOutputStream capturingStream = new ServletOutputStream() {
        @Override public boolean isReady() { return true; }
        @Override public void setWriteListener(WriteListener l) {}
        @Override public void write(int b) { buffer.write(b); }
        @Override public void write(byte[] b, int off, int len) { buffer.write(b, off, len); }
    };

    CapturingResponseWrapper(HttpServletResponse response) {
        super(response);
    }

    @Override
    public void setContentType(String type) {
        super.setContentType(type);
        if (type != null && type.contains("charset=")) {
            charset = type.substring(type.indexOf("charset=") + 8).split(";")[0].trim();
        }
    }

    @Override
    public void setContentLength(int len) { /* suppress — we'll recalculate */ }

    @Override
    public void setContentLengthLong(long len) { /* suppress */ }

    @Override
    public ServletOutputStream getOutputStream() { return capturingStream; }

    @Override
    public PrintWriter getWriter() throws IOException {
        if (writer == null) {
            writer = new PrintWriter(new OutputStreamWriter(buffer, charset));
        }
        return writer;
    }

    String getCapturedContent() throws IOException {
        if (writer != null) writer.flush();
        return buffer.toString(charset);
    }

    byte[] getRawBytes() {
        if (writer != null) writer.flush();
        return buffer.toByteArray();
    }
}
