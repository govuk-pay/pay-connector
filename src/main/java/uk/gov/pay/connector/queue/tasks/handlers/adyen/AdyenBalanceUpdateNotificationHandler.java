package uk.gov.pay.connector.queue.tasks.handlers.adyen;

import com.adyen.model.balancewebhooks.BalanceAccountBalanceNotificationRequest;
import com.adyen.model.balancewebhooks.BalanceNotificationData;
import com.google.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.gov.pay.connector.gateway.adyen.webhook.AdyenWebhookDeserialiser;
import uk.gov.pay.connector.gateway.exception.AdyenNotificationException;

public class AdyenBalanceUpdateNotificationHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(AdyenBalanceUpdateNotificationHandler.class);
    
    private static final String BALANCE_PLATFORM = "balance_platform";
    private static final String BALANCE_AMOUNT_AVAILABLE = "amount_available";
    private static final String ENVIRONMENT = "environment";

    private final AdyenWebhookDeserialiser adyenWebhookDeserialiser;

    @Inject
    public AdyenBalanceUpdateNotificationHandler(AdyenWebhookDeserialiser adyenWebhookDeserialiser) {
        this.adyenWebhookDeserialiser = adyenWebhookDeserialiser;
    }

    public void process(String notificationPayload) {
        BalanceAccountBalanceNotificationRequest balanceNotificationRequest =
                adyenWebhookDeserialiser.deserialiseBalanceUpdatePayload(notificationPayload);

        BalanceNotificationData balanceNotificationData = balanceNotificationRequest.getData();

        if (balanceNotificationData == null) {
            LOGGER.error("Adyen balance notification data is empty");
            throw new AdyenNotificationException("Adyen balance notification data is empty");
        }

        LOGGER.atInfo()
                .setMessage("Adyen balance has dropped below configured threshold")
                .addKeyValue(BALANCE_AMOUNT_AVAILABLE, balanceNotificationData.getBalances().getAvailable())
                .addKeyValue(BALANCE_PLATFORM, balanceNotificationData.getBalancePlatform())
                .addKeyValue(ENVIRONMENT, balanceNotificationRequest.getEnvironment())
                .log();
    }
}
