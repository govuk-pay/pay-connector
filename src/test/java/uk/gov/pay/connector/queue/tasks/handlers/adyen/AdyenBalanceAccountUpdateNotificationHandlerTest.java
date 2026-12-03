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
class AdyenBalanceAccountUpdateNotificationHandlerTest {

    @Mock
    private AdyenWebhookDeserialiser adyenWebhookDeserialiser;

    @RegisterExtension
    LogCapturer logs = LogCapturer.create().captureForType(AdyenBalanceAccountUpdateNotificationHandler.class);

    private BalanceAccountBalanceNotificationRequest balanceAccountBalanceNotificationRequest;

    private AdyenBalanceAccountUpdateNotificationHandler adyenBalanceAccountUpdateNotificationHandler;

    @BeforeEach
    void setUp() {
        adyenBalanceAccountUpdateNotificationHandler = new AdyenBalanceAccountUpdateNotificationHandler(
                adyenWebhookDeserialiser);
        balanceAccountBalanceNotificationRequest = createBalanceAccountUpdateNotificationRequest();
    }
    
    @Test
    void shouldLogMessageWhenBalanceAccountUpdateWebhookReceived(){
        String payload = "{}";

        when(adyenWebhookDeserialiser.deserialiseBalanceAccountUpdatePayload(payload))
                .thenReturn(balanceAccountBalanceNotificationRequest);
        
        adyenBalanceAccountUpdateNotificationHandler.process(payload);
        
        verify(adyenWebhookDeserialiser).deserialiseBalanceAccountUpdatePayload(payload);
        
        logs.assertContains("Adyen balance account has dropped below configured threshold");
    }

    @Test
    void shouldThrowAdyenNotificationExceptionWhenDataIsNull(){
        String payload = "{}";

        BalanceAccountBalanceNotificationRequest emptyRequest = new BalanceAccountBalanceNotificationRequest();

        when(adyenWebhookDeserialiser.deserialiseBalanceAccountUpdatePayload(payload))
                .thenReturn(emptyRequest);

        AdyenNotificationException exception = assertThrows(AdyenNotificationException.class,
                () -> adyenBalanceAccountUpdateNotificationHandler.process(payload)
        );

        verify(adyenWebhookDeserialiser).deserialiseBalanceAccountUpdatePayload(payload);

        assertEquals("Adyen balance account notification data is empty", exception.getMessage());
        logs.assertDoesNotContain("Adyen balance account has dropped below configured threshold");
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
