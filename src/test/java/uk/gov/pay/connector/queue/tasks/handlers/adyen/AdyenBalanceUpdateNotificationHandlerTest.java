package uk.gov.pay.connector.queue.tasks.handlers.adyen;

import com.adyen.model.balancewebhooks.BalanceAccountBalanceNotificationRequest;
import com.adyen.model.balancewebhooks.BalanceNotificationData;
import com.adyen.model.balancewebhooks.Balances;
import io.github.netmikey.logunit.api.LogCapturer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.pay.connector.gateway.adyen.webhook.AdyenWebhookDeserialiser;
import uk.gov.pay.connector.gateway.exception.AdyenNotificationException;

import java.time.OffsetDateTime;

import static com.adyen.model.balancewebhooks.BalanceAccountBalanceNotificationRequest.TypeEnum.BALANCEPLATFORM_BALANCEACCOUNT_BALANCE_UPDATED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdyenBalanceUpdateNotificationHandlerTest {

    @Mock
    private AdyenWebhookDeserialiser adyenWebhookDeserialiser;

    @RegisterExtension
    LogCapturer logs = LogCapturer.create().captureForType(AdyenBalanceUpdateNotificationHandler.class);

    private BalanceAccountBalanceNotificationRequest balanceAccountBalanceNotificationRequest;

    private AdyenBalanceUpdateNotificationHandler adyenBalanceUpdateNotificationHandler;

    @BeforeEach
    void setUp() {
        adyenBalanceUpdateNotificationHandler = new AdyenBalanceUpdateNotificationHandler(
                adyenWebhookDeserialiser);
        balanceAccountBalanceNotificationRequest = createBalanceAccountUpdateNotificationRequest();
    }

    @Test
    void shouldLogMessageWhenBalanceAccountUpdateWebhookReceived(){
        String payload = "{}";

        when(adyenWebhookDeserialiser.deserialiseBalanceUpdatePayload(payload))
                .thenReturn(balanceAccountBalanceNotificationRequest);

        adyenBalanceUpdateNotificationHandler.process(payload);

        verify(adyenWebhookDeserialiser).deserialiseBalanceUpdatePayload(payload);

        logs.assertContains("Adyen balance has dropped below configured threshold");
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenDataIsNull(){
        String payload = "{}";

        BalanceAccountBalanceNotificationRequest emptyRequest = new BalanceAccountBalanceNotificationRequest();

        when(adyenWebhookDeserialiser.deserialiseBalanceUpdatePayload(payload))
                .thenReturn(emptyRequest);

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenBalanceUpdateNotificationHandler.process(payload)
        );

        verify(adyenWebhookDeserialiser).deserialiseBalanceUpdatePayload(payload);

        assertEquals("Adyen balance notification data is empty", exception.getMessage());
        logs.assertDoesNotContain("Adyen balance has dropped below configured threshold");
    }

    private BalanceAccountBalanceNotificationRequest createBalanceAccountUpdateNotificationRequest() {
        BalanceAccountBalanceNotificationRequest request = new BalanceAccountBalanceNotificationRequest();
        request.setEnvironment("some-environment");
        request.setType(BALANCEPLATFORM_BALANCEACCOUNT_BALANCE_UPDATED);

        var balances = new Balances();
        balances.available(-1000L);

        BalanceNotificationData balanceNotificationData = new BalanceNotificationData();
        balanceNotificationData.setBalancePlatform("some-balance-platform");
        balanceNotificationData.setCreationDate(OffsetDateTime.parse("2024-07-02T02:01:08+02:00"));
        balanceNotificationData.setBalances(balances);

        request.setData(balanceNotificationData);

        return request;
    }
}
