package uk.gov.pay.connector.queue.tasks.handlers.adyen;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import uk.gov.pay.connector.extension.AppWithPostgresAndSqsExtension;
import uk.gov.pay.connector.util.TestTemplateResourceLoader;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static uk.gov.pay.connector.gateway.PaymentGatewayName.ADYEN;
import static uk.gov.pay.connector.gatewayaccount.model.GatewayAccountType.LIVE;
import static uk.gov.pay.connector.gatewayaccountcredentials.model.GatewayAccountCredentialState.CREATED;
import static uk.gov.pay.connector.util.AddGatewayAccountCredentialsParams.AddGatewayAccountCredentialsParamsBuilder.anAddGatewayAccountCredentialsParams;
import static uk.gov.pay.connector.util.RandomTestDataGeneratorUtils.secureRandomLong;
import static uk.gov.pay.connector.util.TestTemplateResourceLoader.ADYEN_CONFIGURATION_NOTIFICATION;
import static uk.gov.pay.connector.util.TestTemplateResourceLoader.load;

class AdyenAccountHolderNotificationHandlerIT {

    @RegisterExtension
    public static AppWithPostgresAndSqsExtension app = new AppWithPostgresAndSqsExtension();

    private static final String accountHolderIdOne = "AH32DBQ22322CV5QCBNZ99XZ2";
    private static final Long adyenGatewayAccountId = secureRandomLong();
    private static final String serviceId = "service-123";

    @Test
    void shouldProcessAdyenConfigurationWebhook() {
        AdyenWebhookTaskHandler taskHandler = app.getInstanceFromGuiceContainer(AdyenWebhookTaskHandler.class);

        setUpTestAccount();

        String payload = TestTemplateResourceLoader.load(ADYEN_CONFIGURATION_NOTIFICATION)
                .replace("{{receivePayments_verificationStatus}}", "invalid")
                .replace("{{sendToBalanceAccount_verificationStatus}}", "valid")
                .replace("{{accountHolderId}}", accountHolderIdOne)
                .replace("{{environment}}", "test");

        taskHandler.processAdyenConfigurationWebhookNotification(payload);

        var adyenAccountCapabilities = app.getDatabaseTestHelper().getAdyenAccountCapabilities(adyenGatewayAccountId).getFirst();

        assertThat(adyenAccountCapabilities, hasEntry("receive_from_platform_payments", true));
        assertThat(adyenAccountCapabilities, hasEntry("receive_from_balance_account", true));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_balance_account", true));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_transfer_instrument", false));
        assertThat(adyenAccountCapabilities, hasEntry("receive_payments", false));

        // Second submission to check handling of repeated webhooks
        String secondPayload = TestTemplateResourceLoader.load(ADYEN_CONFIGURATION_NOTIFICATION)
                .replace("{{receivePayments_verificationStatus}}", "valid")
                .replace("{{sendToBalanceAccount_verificationStatus}}", "invalid")
                .replace("{{accountHolderId}}", accountHolderIdOne)
                .replace("{{environment}}", "test");

        taskHandler.processAdyenConfigurationWebhookNotification(secondPayload);

        adyenAccountCapabilities = app.getDatabaseTestHelper().getAdyenAccountCapabilities(adyenGatewayAccountId).getFirst();

        assertThat(adyenAccountCapabilities, hasEntry("receive_from_platform_payments", true));
        assertThat(adyenAccountCapabilities, hasEntry("receive_from_balance_account", true));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_balance_account", false));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_transfer_instrument", false));
        assertThat(adyenAccountCapabilities, hasEntry("receive_payments", true));
    }

    @Test
    void shouldUpdateCapabilitiesForMatchingCredentialOnlyWhenGatewayHasMultipleCredentials() {
        AdyenAccountHolderNotificationHandler handler = app.getInstanceFromGuiceContainer(AdyenAccountHolderNotificationHandler.class);

        var accountHolderIdTwo = "AH32DBQ22322CV5QCBNZ99XZ3";
        var credentialIdOne = 7001L;
        var credentialIdTwo = 7002L;

        app.getDatabaseFixtures()
                .aTestAccount()
                .withAccountId(adyenGatewayAccountId)
                .withServiceId(serviceId)
                .withPaymentProvider(ADYEN.getName())
                .withType(LIVE)
                .withGatewayAccountCredentials(List.of(
                        anAddGatewayAccountCredentialsParams()
                                .withId(credentialIdOne)
                                .withGatewayAccountId(adyenGatewayAccountId)
                                .withPaymentProvider(ADYEN.getName())
                                .withCredentials(Map.of(
                                        "legal_entity_id", "LEM0000000000000001",
                                        "store_id", "ST00000000000000000000001",
                                        "account_holder_id", accountHolderIdOne,
                                        "balance_account_id", "BA0000000000000000000001"))
                                .build(),
                        anAddGatewayAccountCredentialsParams()
                                .withId(credentialIdTwo)
                                .withGatewayAccountId(adyenGatewayAccountId)
                                .withPaymentProvider(ADYEN.getName())
                                .withCredentials(
                                        Map.of(
                                                "legal_entity_id", "LEM0000000000000002",
                                                "store_id", "ST00000000000000000000002",
                                                "account_holder_id", accountHolderIdTwo,
                                                "balance_account_id", "BA0000000000000000000002"))
                                .build()))
                .insert();

        handler.process(configurationPayload(accountHolderIdOne, "valid", "invalid", "invalid"));
        handler.process(configurationPayload(accountHolderIdTwo, "invalid", "invalid", "invalid"));
        handler.process(configurationPayload(accountHolderIdOne, "invalid", "valid", "invalid"));

        var credentialOneCapabilities = getCapabilitiesByCredentialId(credentialIdOne);
        var credentialTwoCapabilities = getCapabilitiesByCredentialId(credentialIdTwo);

        assertThat(credentialOneCapabilities, hasEntry("receive_from_platform_payments", true));
        assertThat(credentialOneCapabilities, hasEntry("receive_from_balance_account", true));
        assertThat(credentialOneCapabilities, hasEntry("send_to_balance_account", false));
        assertThat(credentialOneCapabilities, hasEntry("send_to_transfer_instrument", false));
        assertThat(credentialOneCapabilities, hasEntry("receive_payments", true));

        assertThat(credentialTwoCapabilities, hasEntry("receive_from_platform_payments", true));
        assertThat(credentialTwoCapabilities, hasEntry("receive_from_balance_account", true));
        assertThat(credentialTwoCapabilities, hasEntry("send_to_balance_account", false));
        assertThat(credentialTwoCapabilities, hasEntry("send_to_transfer_instrument", false));
        assertThat(credentialTwoCapabilities, hasEntry("receive_payments", false));
    }

    @Test
    void shouldActivateCredentialsWhenAllConfigurationWebhooksAreReceivedAndValid() {
        AdyenAccountHolderNotificationHandler handler = app.getInstanceFromGuiceContainer(AdyenAccountHolderNotificationHandler.class);

        setUpTestAccount();

        handler.process(configurationPayload(accountHolderIdOne, "invalid", "valid", "valid"));

        var adyenAccountCapabilities = app.getDatabaseTestHelper().getAdyenAccountCapabilities(adyenGatewayAccountId).getFirst();

        assertThat(adyenAccountCapabilities, hasEntry("receive_from_platform_payments", true));
        assertThat(adyenAccountCapabilities, hasEntry("receive_from_balance_account", true));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_balance_account", false));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_transfer_instrument", true));
        assertThat(adyenAccountCapabilities, hasEntry("receive_payments", true));

        handler.process(configurationPayload(accountHolderIdOne, "valid", "valid", "valid"));

        adyenAccountCapabilities = app.getDatabaseTestHelper().getAdyenAccountCapabilities(adyenGatewayAccountId).getFirst();

        assertThat(adyenAccountCapabilities, hasEntry("receive_from_platform_payments", true));
        assertThat(adyenAccountCapabilities, hasEntry("receive_from_balance_account", true));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_balance_account", true));
        assertThat(adyenAccountCapabilities, hasEntry("send_to_transfer_instrument", true));
        assertThat(adyenAccountCapabilities, hasEntry("receive_payments", true));

        var credentials = app.getDatabaseTestHelper().getGatewayAccountCredentialsForAccount(adyenGatewayAccountId).getFirst();

        assertThat(credentials.get("state"), is("ACTIVE"));
        assertNotNull(credentials.get("active_start_date"));
    }

    private String configurationPayload(String accountHolderId, String sendToBalanceStatus, String receivePaymentsStatus, String sendToTransferInstrumentStatus) {
        return load(ADYEN_CONFIGURATION_NOTIFICATION)
                .replace("{{sendToBalanceAccount_verificationStatus}}", sendToBalanceStatus)
                .replace("{{receivePayments_verificationStatus}}", receivePaymentsStatus)
                .replace("{{sendToTransferInstrument_verificationStatus}}", sendToTransferInstrumentStatus)
                .replace("{{accountHolderId}}", accountHolderId)
                .replace("{{environment}}", "test");
    }

    private Map<String, Object> getCapabilitiesByCredentialId(Long credentialId) {
        var capabilities = app.getDatabaseTestHelper().getAdyenAccountCapabilities(adyenGatewayAccountId);
        assertThat(capabilities.size(), is(2));

        return capabilities.stream()
                .filter(row -> ((Number) row.get("gateway_account_credential_id")).longValue() == credentialId)
                .findFirst()
                .orElseThrow();
    }

    private static void setUpTestAccount() {
        var adyenCredentialsParams = anAddGatewayAccountCredentialsParams()
                .withGatewayAccountId(adyenGatewayAccountId)
                .withPaymentProvider(ADYEN.getName())
                .withState(CREATED)
                .withCredentials(Map.of("legal_entity_id", "LEM0000000000000001",
                        "store_id", "ST00000000000000000000001",
                        "account_holder_id", accountHolderIdOne,
                        "balance_account_id", "BA0000000000000000000001"))
                .build();

        app.getDatabaseFixtures()
                .aTestAccount()
                .withAccountId(adyenGatewayAccountId)
                .withServiceId(serviceId)
                .withPaymentProvider(ADYEN.getName())
                .withType(LIVE)
                .withGatewayAccountCredentials(Collections.singletonList(adyenCredentialsParams))
                .insert();
    }
}
