package uk.gov.pay.connector.queue.tasks.handlers.adyen;

import com.adyen.model.configurationwebhooks.AccountHolder;
import com.adyen.model.configurationwebhooks.AccountHolderCapability;
import com.adyen.model.configurationwebhooks.AccountHolderCapability.VerificationStatusEnum;
import com.adyen.model.configurationwebhooks.AccountHolderNotificationData;
import com.adyen.model.configurationwebhooks.AccountHolderNotificationRequest;
import io.github.netmikey.logunit.api.LogCapturer;
import org.hamcrest.core.Is;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.pay.connector.gateway.adyen.webhook.AdyenWebhookDeserialiser;
import uk.gov.pay.connector.gateway.exception.AdyenNotificationException;
import uk.gov.pay.connector.gatewayaccount.dao.AdyenAccountCapabilitiesDao;
import uk.gov.pay.connector.gatewayaccount.model.AdyenAccountCapabilitiesEntity;
import uk.gov.pay.connector.gatewayaccount.model.AdyenCredentials;
import uk.gov.pay.connector.gatewayaccount.model.GatewayAccountEntity;
import uk.gov.pay.connector.gatewayaccountcredentials.dao.GatewayAccountCredentialsDao;
import uk.gov.pay.connector.gatewayaccountcredentials.model.GatewayAccountCredentialsEntity;

import java.time.Instant;
import java.time.InstantSource;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.adyen.model.configurationwebhooks.AccountHolderCapability.VerificationStatusEnum.INVALID;
import static com.adyen.model.configurationwebhooks.AccountHolderCapability.VerificationStatusEnum.VALID;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.pay.connector.gateway.PaymentGatewayName.ADYEN;
import static uk.gov.pay.connector.gatewayaccount.model.GatewayAccountType.TEST;
import static uk.gov.pay.connector.gatewayaccountcredentials.model.GatewayAccountCredentialState.ACTIVE;
import static uk.gov.pay.connector.gatewayaccountcredentials.model.GatewayAccountCredentialState.CREATED;

@ExtendWith(MockitoExtension.class)
class AdyenAccountHolderNotificationHandlerTest {

    @RegisterExtension
    LogCapturer logs = LogCapturer.create().captureForType(AdyenAccountHolderNotificationHandler.class);

    @Mock
    private AdyenWebhookDeserialiser mockAdyenWebhookDeserialiser;

    @Mock
    private GatewayAccountCredentialsDao mockGatewayAccountCredentialsDao;

    @Mock
    private AdyenAccountCapabilitiesDao mockAdyenAccountCapabilitiesDao;

    private static final Instant NOW = Instant.parse("2026-12-10T10:30:00Z");

    private AdyenAccountHolderNotificationHandler adyenAccountHolderNotificationHandler;

    private AccountHolderNotificationRequest accountHolderNotificationRequest;

    private final String payload = "{}";

    @BeforeEach
    void setUp() {
        adyenAccountHolderNotificationHandler = new AdyenAccountHolderNotificationHandler(mockAdyenWebhookDeserialiser,
                mockGatewayAccountCredentialsDao, mockAdyenAccountCapabilitiesDao, InstantSource.fixed(NOW));
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenDataIsNull() {

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(new AccountHolderNotificationRequest());

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenAccountHolderNotificationHandler.process(payload)
        );

        assertThat(exception.getMessage(), is("Adyen account holder notification data is empty"));
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenAccountHolderIsNull() {

        accountHolderNotificationRequest = createAdyenAccountHolderNotificationRequest();
        var data = new AccountHolderNotificationData();
        accountHolderNotificationRequest.setData(data);

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenAccountHolderNotificationHandler.process(payload)
        );

        assertThat(exception.getMessage(), is("Adyen account holder notification is missing account holder id"));
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenAccountHolderIdIsNull() {

        accountHolderNotificationRequest = createAdyenAccountHolderNotificationRequest();
        var data = new AccountHolderNotificationData();
        var accountHolder = new AccountHolder();
        data.setAccountHolder(accountHolder);
        accountHolderNotificationRequest.setData(data);

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenAccountHolderNotificationHandler.process(payload)
        );

        assertThat(exception.getMessage(), is("Adyen account holder notification is missing account holder id"));
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenAccountHolderIdIsBlank() {

        accountHolderNotificationRequest = createAdyenAccountHolderNotificationRequest();
        var data = new AccountHolderNotificationData();
        var accountHolder = new AccountHolder();
        accountHolder.setId("");
        data.setAccountHolder(accountHolder);
        accountHolderNotificationRequest.setData(data);

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenAccountHolderNotificationHandler.process(payload)
        );

        assertThat(exception.getMessage(), is("Adyen account holder notification is missing account holder id"));
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenGatewayAccountCredentialsIsEmpty() {

        setupAdyenWebhookRequest(null);

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(any(), any(), any()))
                .thenReturn(Optional.empty());

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenAccountHolderNotificationHandler.process(payload)
        );

        verify(mockGatewayAccountCredentialsDao).findByPaymentProviderAndCredentialsKeyValue(any(), any(), any());

        assertThat(exception.getMessage(), is("No Adyen gateway account credentials found for account holder webhook"));
    }

    @ParameterizedTest
    @CsvSource({
            "true,VALID,true",
            "false,INVALID,false"
    })
    void shouldProcessAccountHolderWebhookWithCapabilities(Boolean allowed, VerificationStatusEnum verificationStatus,
                                                           Boolean capabilityReady) {

        Map<String, AccountHolderCapability> capabilities = createAccountCapabilities(allowed, verificationStatus);

        var accountHolder = setupAdyenWebhookRequest(capabilities);

        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));
        when(mockAdyenAccountCapabilitiesDao.findByGatewayAccountCredentialId(anyLong())).thenReturn(Optional.empty());

        adyenAccountHolderNotificationHandler.process(payload);

        verify(mockGatewayAccountCredentialsDao).findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId());
        ArgumentCaptor<AdyenAccountCapabilitiesEntity> entityArgumentCaptor = ArgumentCaptor.forClass(AdyenAccountCapabilitiesEntity.class);
        verify(mockAdyenAccountCapabilitiesDao).merge(entityArgumentCaptor.capture());

        AdyenAccountCapabilitiesEntity entity = entityArgumentCaptor.getValue();

        assertThat(entity.isSendToBalanceAccount(), Is.is(capabilityReady));
        assertThat(entity.isReceiveFromPlatformAccount(), Is.is(capabilityReady));
        assertThat(entity.isReceivePayments(), Is.is(capabilityReady));
        assertThat(entity.isSendToTransferInstrument(), Is.is(capabilityReady));
        assertThat(entity.isReceiveFromBalanceAccount(), Is.is(capabilityReady));

        logs.assertContains("Received Adyen account holder update webhook");

        List<String> expectedCapabilities = List.of(
                "receiveFromPlatformPayments",
                "receiveFromBalanceAccount",
                "sendToBalanceAccount",
                "sendToTransferInstrument",
                "receivePayments"
        );

        var updateEvents = logs.getEvents().stream()
                .filter(event -> event.getMessage().equals("Updated Adyen capability"))
                .toList();
        assertThat(updateEvents.size(), is(5));

        expectedCapabilities.forEach(expectedCapability -> assertThat(
                updateEvents.stream()
                        .flatMap(event -> event.getKeyValuePairs().stream())
                        .filter(pair -> pair.key.equals("capability_name"))
                        .map(pair -> String.valueOf(pair.value))
                        .toList(),
                hasItems(expectedCapability)
        ));

        updateEvents.forEach(event -> assertThat(
                event.getKeyValuePairs().stream()
                        .anyMatch(pair -> pair.key.equals("capability_valid_and_allowed")
                                && pair.value.equals(capabilityReady)),
                is(true)
        ));
    }

    @Test
    void shouldProcessAccountHolderWebhookWithNoCapabilities() {

        var accountHolder = setupAdyenWebhookRequest(null);

        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));
        when(mockAdyenAccountCapabilitiesDao.findByGatewayAccountCredentialId(anyLong())).thenReturn(Optional.empty());

        adyenAccountHolderNotificationHandler.process(payload);

        verify(mockAdyenAccountCapabilitiesDao, never()).persist(any());

        logs.assertContains("Ignoring Adyen account holder update webhook with no capabilities");
    }

    @Test
    void shouldProcessAccountHolderWebhookWithUnexpectedCapabilities() {    

        var accountCapability = new AccountHolderCapability();
        accountCapability.setVerificationStatus(VALID);
        accountCapability.setAllowed(true);
        
        var unexpectedCapability = "someUnexpectedCapability";

        var capabilities = Map.of(
                unexpectedCapability, accountCapability
        );

        var accountHolder = setupAdyenWebhookRequest(capabilities);

        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));
        when(mockAdyenAccountCapabilitiesDao.findByGatewayAccountCredentialId(anyLong())).thenReturn(Optional.empty());

        adyenAccountHolderNotificationHandler.process(payload);

        logs.assertContains("Received unexpected Adyen account capability");
        var unexpectedCapabilityEvent = logs.getEvents().stream()
                .filter(event -> event.getMessage().equals("Received unexpected Adyen account capability"))
                .findFirst()
                .orElseThrow();
        assertThat(unexpectedCapabilityEvent.getLevel().toString(), is("ERROR"));
        assertThat(unexpectedCapabilityEvent.getKeyValuePairs().stream()
                        .anyMatch(pair -> pair.key.equals("capability_name")
                        && pair.value.equals(unexpectedCapability)), is(true));
        logs.assertDoesNotContain("account capability to value");
    }

    @Test
    void shouldActivateCredentialWhenAllCapabilitiesAreTrue() {
        var accountHolder = setupAdyenWebhookRequest(createAccountCapabilities(true, VALID));
        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));

        adyenAccountHolderNotificationHandler.process(payload);

        logs.assertContains("Adyen gateway account credential is now ACTIVE");
        assertThat(adyenGatewayAccountCredentialsEntity.getState(), is(ACTIVE));
        assertThat(adyenGatewayAccountCredentialsEntity.getActiveStartDate(), is(NOW));

        ArgumentCaptor<GatewayAccountCredentialsEntity> credentialEntityArgumentCaptor = ArgumentCaptor.forClass(GatewayAccountCredentialsEntity.class);
        verify(mockGatewayAccountCredentialsDao).merge(credentialEntityArgumentCaptor.capture());
    }

    @Test
    void shouldNotActivateCredentialWhenCapabilitiesAreFalse() {
        var accountHolder = setupAdyenWebhookRequest(createAccountCapabilities(false, INVALID));
        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));

        adyenAccountHolderNotificationHandler.process(payload);

        logs.assertDoesNotContain("Adyen gateway account credential is now ACTIVE");
        assertThat(adyenGatewayAccountCredentialsEntity.getState(), is(CREATED));
        assertNull(adyenGatewayAccountCredentialsEntity.getActiveStartDate());
        verifyNoMoreInteractions(mockGatewayAccountCredentialsDao);
    }
    
    @Test
    void shouldNotActivateCredentialWhenSomeCapabilitiesAreMissing() {
        var accountCapability = new AccountHolderCapability();
        accountCapability.setVerificationStatus(VALID);
        accountCapability.setAllowed(true);
        var capabilities = Map.of(
                "receiveFromPlatformPayments", accountCapability,
                "receiveFromBalanceAccount", accountCapability);
        
        var accountHolder = setupAdyenWebhookRequest(capabilities);
        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));

        adyenAccountHolderNotificationHandler.process(payload);

        logs.assertDoesNotContain("Adyen gateway account credential is now ACTIVE");
        assertThat(adyenGatewayAccountCredentialsEntity.getState(), is(CREATED));
        assertNull(adyenGatewayAccountCredentialsEntity.getActiveStartDate());
        verifyNoMoreInteractions(mockGatewayAccountCredentialsDao);
    }

    @Test
    void shouldNotActivateCredentialWhenActiveCredentialAlreadyExists() {
        var accountHolder = setupAdyenWebhookRequest(createAccountCapabilities(true, VALID));
        var adyenGatewayAccountCredentialsEntity = setupGatewayAccountEntity();

        when(mockAdyenWebhookDeserialiser.deserialiseAccountHolderPayload(any())).thenReturn(accountHolderNotificationRequest);
        when(mockGatewayAccountCredentialsDao.findByPaymentProviderAndCredentialsKeyValue(ADYEN.getName(),
                AdyenCredentials.ADYEN_ACCOUNT_HOLDER_ID,
                accountHolder.getId())).thenReturn(Optional.of(adyenGatewayAccountCredentialsEntity));
        when(mockGatewayAccountCredentialsDao.hasActiveCredentials(adyenGatewayAccountCredentialsEntity.getGatewayAccountId())).thenReturn(true);

        adyenAccountHolderNotificationHandler.process(payload);

        logs.assertDoesNotContain("Adyen gateway account credential is now ACTIVE");
        assertThat(adyenGatewayAccountCredentialsEntity.getState(), is(CREATED));
        assertNull(adyenGatewayAccountCredentialsEntity.getActiveStartDate());
        verifyNoMoreInteractions(mockGatewayAccountCredentialsDao);
    }

    private static Map<String, AccountHolderCapability> createAccountCapabilities(Boolean allowed, VerificationStatusEnum verificationStatus) {
        var accountCapability = new AccountHolderCapability();
        accountCapability.setVerificationStatus(verificationStatus);
        accountCapability.setAllowed(allowed);

        return Map.of(
                "receiveFromPlatformPayments", accountCapability,
                "receiveFromBalanceAccount", accountCapability,
                "sendToBalanceAccount", accountCapability,
                "sendToTransferInstrument", accountCapability,
                "receivePayments", accountCapability
        );
    }

    private static @NonNull AccountHolderNotificationRequest createAdyenAccountHolderNotificationRequest() {
        var request = new AccountHolderNotificationRequest();
        request.setEnvironment("test");
        request.setTimestamp(OffsetDateTime.now());
        request.setType(AccountHolderNotificationRequest.TypeEnum.BALANCEPLATFORM_ACCOUNTHOLDER_UPDATED);
        return request;
    }

    private @NonNull GatewayAccountCredentialsEntity setupGatewayAccountEntity() {
        GatewayAccountEntity gatewayAccountEntity = new GatewayAccountEntity(TEST);
        var adyenGatewayAccountCredentialsEntity = new GatewayAccountCredentialsEntity(gatewayAccountEntity, ADYEN.getName(),
                Map.of("legal_entity_id", "LEM0000000000000001",
                        "store_id", "ST00000000000000000000001",
                        "account_holder_id", "AH3227C223222H5J4DCLW9VBV",
                        "balance_account_id", "BA0000000000000000000001"), CREATED);
        adyenGatewayAccountCredentialsEntity.setId(1L);
        gatewayAccountEntity.setGatewayAccountCredentials(List.of(adyenGatewayAccountCredentialsEntity));
        return adyenGatewayAccountCredentialsEntity;
    }

    private @NonNull AccountHolder setupAdyenWebhookRequest(Map<String, AccountHolderCapability> capabilities) {
        accountHolderNotificationRequest = createAdyenAccountHolderNotificationRequest();
        var data = new AccountHolderNotificationData();
        var accountHolder = new AccountHolder();
        accountHolder.setId("someId");
        accountHolder.setLegalEntityId("LE00000000000000000001");
        accountHolder.setDescription("Bruce Wayne");
        data.setAccountHolder(accountHolder);
        data.getAccountHolder().setCapabilities(capabilities);
        accountHolderNotificationRequest.setData(data);
        return accountHolder;
    }
}
