package uk.gov.pay.connector.queue.tasks.handlers.adyen;

import com.adyen.model.balancewebhooks.BalanceAccountBalanceNotificationRequest;
import com.adyen.model.balancewebhooks.BalanceNotificationData;
import com.google.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import uk.gov.pay.connector.gateway.adyen.webhook.AdyenWebhookDeserialiser;
import uk.gov.pay.connector.gateway.exception.AdyenNotificationException;

public class AdyenBalanceAccountUpdateNotificationHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(AdyenBalanceAccountUpdateNotificationHandler.class);
    
    private static final String BALANCE_PLATFORM_ID = "balance_platform_id";
    private static final String ENVIRONMENT = "environment";

    private final AdyenWebhookDeserialiser adyenWebhookDeserialiser;

    @Inject
    public AdyenBalanceAccountUpdateNotificationHandler(AdyenWebhookDeserialiser adyenWebhookDeserialiser) {
        this.adyenWebhookDeserialiser = adyenWebhookDeserialiser;
    }

    public void process(String notificationPayload) {
        BalanceAccountBalanceNotificationRequest balanceAccountNotificationRequest =
                adyenWebhookDeserialiser.deserialiseBalanceAccountUpdatePayload(notificationPayload);
        
        BalanceNotificationData balanceNotificationData = balanceAccountNotificationRequest.getData();

        if (balanceNotificationData == null) {
            LOGGER.error("Adyen balance account notification data is empty");
            throw new AdyenNotificationException("Adyen balance account notification data is empty");
        }
        
        MDC.put(BALANCE_PLATFORM_ID, balanceNotificationData.getBalancePlatform());
        MDC.put(ENVIRONMENT, balanceAccountNotificationRequest.getEnvironment());

        LOGGER.info("Adyen balance account has dropped below configured threshold");
    }
}
