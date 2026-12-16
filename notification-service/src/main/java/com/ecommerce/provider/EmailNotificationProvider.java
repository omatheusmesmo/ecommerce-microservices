package com.ecommerce.provider;

import com.ecommerce.client.BrevoEmailClient;
import com.ecommerce.dto.BrevoEmailRequest;
import com.ecommerce.dto.NotificationRequest;
import com.ecommerce.enums.NotificationChannel;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@ApplicationScoped
public class EmailNotificationProvider extends AbstractNotificationProvider {

    @Inject
    BrevoEmailClient brevoClient;

    @Inject
    EmailContentRenderer contentRenderer;

    @ConfigProperty(name = "notification.email.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "brevo.sender.name", defaultValue = "E-commerce Notifications")
    String senderName;

    @ConfigProperty(name = "brevo.sender.email", defaultValue = "noreply@ecommerce.com")
    String senderEmail;

    @Override
    protected void doSend(NotificationRequest request) {
        if (!brevoClient.isConfigured()) {
            log.warn("Brevo API not configured, skipping email");
            return;
        }

        String customerName = extractCustomerName(request);
        String htmlContent = contentRenderer.renderHtml(request);
        String textContent = request.message();

        BrevoEmailRequest emailRequest = BrevoEmailRequest.builder()
                .sender(senderName, senderEmail)
                .to(request.recipient(), customerName)
                .subject(request.subject())
                .htmlContent(htmlContent)
                .textContent(textContent)
                .params(request.data())
                .build();

        brevoClient.sendEmail(emailRequest);
    }

    @Override
    public NotificationChannel getChannel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public boolean isEnabled() {
        return enabled && brevoClient.isConfigured();
    }

    private String extractCustomerName(NotificationRequest request) {
        if (request.data() != null && request.data().containsKey("customerName")) {
            return String.valueOf(request.data().get("customerName"));
        }
        return request.recipient().split("@")[0];
    }
}
