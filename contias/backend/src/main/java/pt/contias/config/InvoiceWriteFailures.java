package pt.contias.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import pt.contias.logging.InvoiceFlowLog;

@Component
class InvoiceWriteFailures implements WebMvcConfigurer, HandlerInterceptor {
    private final InvoiceFlowLog flow;

    InvoiceWriteFailures(InvoiceFlowLog flow) {
        this.flow = flow;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (flow.enabled()) registry.addInterceptor(this).addPathPatterns("/api/invoices", "/api/invoices/*");
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception failure) {
        if (failure == null && response.getStatus() < 400) return;
        String route = request.getMethod() + " " + request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String event = switch (route) {
            case "POST /api/invoices/upload" -> "UPLOAD_FAILED";
            case "POST /api/invoices" -> "SAVE_FAILED";
            case "PUT /api/invoices/{id}" -> "UPDATE_FAILED";
            default -> null;
        };
        if (event == null) return;
        int status = failure == null ? response.getStatus() : 500;
        trace(request).event(event + " httpStatus=" + status);
    }

    private InvoiceFlowLog.Trace trace(HttpServletRequest request) {
        var variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (variables instanceof Map<?, ?> path && path.get("id") instanceof String id) {
            try {
                return flow.invoice(Long.parseLong(id));
            } catch (NumberFormatException ignored) {
                // Invalid path values must never reach the log.
            }
        }
        return flow.request();
    }
}
