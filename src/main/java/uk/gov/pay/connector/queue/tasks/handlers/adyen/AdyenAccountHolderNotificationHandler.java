package uk.gov.pay.connector.queue.tasks.handlers.adyen;

import com.adyen.model.configurationwebhooks.AccountHolderCapability;
import com.google.inject.persist.Transactional;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import uk.gov.pay.connector.gateway.adyen.webhook.AdyenWebhookDeserialiser;
import uk.gov.pay.connector.gateway.exception.AdyenNotificationException;
import uk.gov.pay.connector.gatewayaccount.dao.AdyenAccountCapabilitiesDao;
import uk.gov.pay.connector.gatewayaccount.model.AdyenAccountCapabilitiesEntity;
import uk.gov.pay.connector.gatewayaccount.model.AdyenCredentials;
import uk.gov.pay.connector.gatewayaccountcredentials.dao.GatewayAccountCredentialsDao;
import uk.gov.pay.connector.gatewayaccountcredentials.model.GatewayAccountCredentialsEntity;

import java.time.InstantSource;

import static com.adyen.model.configurationwebhooks.AccountHolderCapability.VerificationStatusEnum.VALID;
import static java.lang.Boolean.TRUE;
import static uk.gov.pay.connector.gateway.PaymentGatewayName.ADYEN;
import static uk.gov.pay.connector.gatewayaccountcredentials.model.GatewayAccountCredentialState.ACTIVE;
import static uk.gov.service.payments.logging.LoggingKeys.GATEWAY_ACCOUNT_ID;

public class AdyenAccountHolderNotificationHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(AdyenAccountHolderNotificationHandler.class);
    private static final String ACCOUNT_HOLDER_ID = "account_holder_id";
    private static final String LEGAL_ENTITY_ID = "legal_entity_id";
    private static final String CAPABILITY_NAME = "capability_name";
    private static final String CAPABILITY_VALID_AND_ALLOWED = "capability_valid_and_allowed";
    public static final String RECEIVE_FROM_PLATFORM_PAYMENTS = "receiveFromPlatformPayments";
    public static final String RECEIVE_FROM_BALANCE_ACCOUNT = "receiveFromBalanceAccount";
    public static final String SEND_TO_BALANCE_ACCOUNT = "sendToBalanceAccount";
    public static final String SEND_TO_TRANSFER_INSTRUMENT = "sendToTransferInstrument";
    public static final String RECEIVE_PAYMENTS = "receivePayments";

    private final AdyenWebhookDeserialiser adyenWebhookDeserialiser;
    private final GatewayAccountCredentialsDao gatewayAccountCredentialsDao;
    private final AdyenAccountCapabilitiesDao adyenAccountCapabilitiesDao;
    private final InstantSource instantSource;

    @Inject
    public AdyenAccountHolderNotificationHandler(AdyenWebhookDeserialiser adyenWebhookDeserialiser,
                                                 GatewayAccountCredentialsDao gatewayAccountCredentialsDao,
                                                 AdyenAccountCapabilitiesDao adyenAccountCapabilitiesDao, InstantSource instantSource) {
        this.adyenWebhookDeserialiser = adyenWebhookDeserialiser;
        this.gatewayAccountCredentialsDao = gatewayAccountCredentialsDao;
        this.adyenAccountCapabilitiesDao = adyenAccountCapabilitiesDao;
        this.instantSource = instantSource;
    }

    @Transactional
    public void process(String payload) {
        var accountHolderNotificationRequest = adyenWebhookDeserialiser.deserialiseAccountHolderPayload(payload);
        var accountHolderNotificationData = accountHolderNotificationRequest.getData();

        if (accountHolderNotificationData == null) {
            LOGGER.atError()
                    .setMessage("Adyen account holder notification data is empty")
                    .log();
            throw new AdyenNotificationException("Adyen account holder notification data is empty");
        }

        var accountHolder = accountHolderNotificationData.getAccountHolder();

        if (accountHolder == null || accountHolder.getId() == null || accountHolder.getId().isBlank()) {
            LOGGER.atError()
                    .setMessage("Adyen account holder notification is missing account holder id")
                    .log();
            throw new AdyenNotificationException("Adyen account holder notification is missing account holder id");
        }

        var legalEntityId = accountHolderNotificationData.getAccountHolder().getLegalEntityId();
        var accountHolderId = accountHolder.getId();

        MDC.put(ACCOUNT_HOLDER_ID, accountHolderId);
        if (legalEntityId != null) {
            MDC.put(LEGAL_ENTITY_ID, legalEntityId);
        }
        try {
            LOGGER.atInfo()
                    .setMessage("Received Adyen account holder update webhook")
                    .log();

            var gatewayAccountCredentials = getGatewayAccountCredentials(accountHolderId);
            var gatewayAccount = gatewayAccountCredentials.getGatewayAccountEntity();

            var adyenAccountCapabilities = adyenAccountCapabilitiesDao.findByGatewayAccountCredentialId(gatewayAccountCredentials.getId())
                    .orElseGet(AdyenAccountCapabilitiesEntity::new);

            var webhookCapabilities = accountHolder.getCapabilities();

            if (webhookCapabilities != null) {
                adyenAccountCapabilities.setGatewayAccount(gatewayAccount);
                adyenAccountCapabilities.setGatewayAccountCredential(gatewayAccountCredentials);
                var gatewayAccountId = gatewayAccount.getId();
                
                webhookCapabilities.forEach((capabilityName, capability) -> {
                    boolean isValidAndAllowed = isIsValidAndAllowed(capability);

                    switch (capabilityName) {
                        case RECEIVE_FROM_PLATFORM_PAYMENTS ->
                                adyenAccountCapabilities.setReceiveFromPlatformAccount(isValidAndAllowed);
                        case RECEIVE_FROM_BALANCE_ACCOUNT ->
                                adyenAccountCapabilities.setReceiveFromBalanceAccount(isValidAndAllowed);
                        case SEND_TO_BALANCE_ACCOUNT ->
                                adyenAccountCapabilities.setSendToBalanceAccount(isValidAndAllowed);
                        case SEND_TO_TRANSFER_INSTRUMENT ->
                                adyenAccountCapabilities.setSendToTransferInstrument(isValidAndAllowed);
                        case RECEIVE_PAYMENTS -> adyenAccountCapabilities.setReceivePayments(isValidAndAllowed);
                        default -> {
                            LOGGER.atError()
                                    .setMessage("Received unexpected Adyen account capability")
                                    .addKeyValue(CAPABILITY_NAME, capabilityName)
                                    .log();
                            return;
                        }
                    }

                    LOGGER.atInfo()
                            .setMessage("Updated Adyen capability")
                            .addKeyValue(CAPABILITY_NAME, capabilityName)
                            .addKeyValue(CAPABILITY_VALID_AND_ALLOWED, isValidAndAllowed)
                            .addKeyValue(GATEWAY_ACCOUNT_ID, gatewayAccountId)
                            .log();
                });

                adyenAccountCapabilitiesDao.merge(adyenAccountCapabilities);

                if (areAllCapabilitiesEnabled(adyenAccountCapabilities) && !gatewayAccountCredentialsDao.hasActiveCredentials(gatewayAccountId)) {
                    gatewayAccountCredentials.setState(ACTIVE);
                    gatewayAccountCredentials.setActiveStartDate(instantSource.instant());
                    gatewayAccountCredentialsDao.merge(gatewayAccountCredentials);

                    LOGGER.atInfo()
                            .setMessage("Adyen gateway account credential is now ACTIVE")
                            .addKeyValue("account_holder_id", accountHolderId)
                            .addKeyValue(GATEWAY_ACCOUNT_ID, gatewayAccountId)
                            .addKeyValue("credential_external_id", gatewayAccountCredentials.getExternalId())
                            .log();
                }
            } else {
                LOGGER.atInfo()
                        .setMessage("Ignoring Adyen account holder update webhook with no capabilities")
                        .log();
            }
        } finally {
            MDC.remove(ACCOUNT_HOLDER_ID);
            MDC.remove(LEGAL_ENTITY_ID);
        }
    }

    private GatewayAccountCredentialsEntity getGatewayAccountCredentials(String accountHolderId) {
        var gatewayAccountCredentials = gatewayAccountCredentialsDao
                .findByPaymentProviderAndCredentialsKeyValue(
                        ADYEN.getName(),
                        AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                        accountHolderId
                );

        if (gatewayAccountCredentials.isEmpty()) {
            LOGGER.atError()
                    .setMessage("No Adyen gateway account credentials found for account holder webhook")
                    .addKeyValue(ACCOUNT_HOLDER_ID, accountHolderId)
                    .log();
            throw new AdyenNotificationException("No Adyen gateway account credentials found for account holder webhook");
        }

        return gatewayAccountCredentials.get();
    }

    private static boolean isIsValidAndAllowed(AccountHolderCapability capability) {
        return VALID.equals(capability.getVerificationStatus())
                && TRUE.equals(capability.getAllowed());
    }

    private static boolean areAllCapabilitiesEnabled(AdyenAccountCapabilitiesEntity adyenAccountCapabilities) {
       return (adyenAccountCapabilities.isReceiveFromPlatformAccount() &&
               adyenAccountCapabilities.isReceiveFromBalanceAccount() &&
               adyenAccountCapabilities.isSendToBalanceAccount() &&
               adyenAccountCapabilities.isSendToTransferInstrument() &&
               adyenAccountCapabilities.isReceivePayments());
    }
}
