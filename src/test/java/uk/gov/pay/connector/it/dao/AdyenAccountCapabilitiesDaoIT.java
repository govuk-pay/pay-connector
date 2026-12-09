package uk.gov.pay.connector.it.dao;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import uk.gov.pay.connector.extension.AppWithPostgresAndSqsExtension;
import uk.gov.pay.connector.gatewayaccount.dao.AdyenAccountCapabilitiesDao;
import uk.gov.pay.connector.gatewayaccount.model.AdyenAccountCapabilitiesEntity;
import uk.gov.pay.connector.gatewayaccountcredentials.dao.GatewayAccountCredentialsDao;

import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static uk.gov.pay.connector.gateway.PaymentGatewayName.ADYEN;
import static uk.gov.pay.connector.gatewayaccount.model.GatewayAccountType.LIVE;
import static uk.gov.pay.connector.util.AddGatewayAccountCredentialsParams.AddGatewayAccountCredentialsParamsBuilder.anAddGatewayAccountCredentialsParams;
import static uk.gov.pay.connector.util.RandomTestDataGeneratorUtils.secureRandomLong;

public class AdyenAccountCapabilitiesDaoIT {

    @RegisterExtension
    public static AppWithPostgresAndSqsExtension app = new AppWithPostgresAndSqsExtension();
    
    private AdyenAccountCapabilitiesDao adyenAccountCapabilitiesDao;
    private GatewayAccountCredentialsDao gatewayAccountCredentialsDao;
    
    @BeforeEach
    public void setUp() {
        adyenAccountCapabilitiesDao = app.getInstanceFromGuiceContainer(AdyenAccountCapabilitiesDao.class);
        gatewayAccountCredentialsDao = app.getInstanceFromGuiceContainer(GatewayAccountCredentialsDao.class);
    }
    
    @Test
    void shouldFindCapabilitiesByGatewayCredentialId() {

        var adyenGatewayAccountId = 500L;
        var accountHolderIdOne = "AH32DBQ22322CV5QCBNZ99XZ2";
        var accountHolderIdTwo = "AH32DBQ22322CV5QCBNZ99XZ3";
        var credentialIdOne = 7001L;
        var credentialIdTwo = 7002L;

        app.getDatabaseFixtures()
                .aTestAccount()
                .withAccountId(adyenGatewayAccountId)
                .withServiceId("service-123")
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
        
        var credentialOne = gatewayAccountCredentialsDao.findById(credentialIdOne).orElseThrow();
        var credentialTwo = gatewayAccountCredentialsDao.findById(credentialIdTwo).orElseThrow();
        
        var firstCapability = new AdyenAccountCapabilitiesEntity();
        firstCapability.setGatewayAccount(credentialOne.getGatewayAccountEntity());
        firstCapability.setGatewayAccountCredential(credentialOne);
        firstCapability.setReceiveFromPlatformAccount(true);
        firstCapability.setReceiveFromBalanceAccount(true);
        firstCapability.setSendToBalanceAccount(false);
        firstCapability.setSendToTransferInstrument(false);
        firstCapability.setReceivePayments(true);
        adyenAccountCapabilitiesDao.merge(firstCapability);

        var secondCapability = new AdyenAccountCapabilitiesEntity();
        secondCapability.setGatewayAccount(credentialOne.getGatewayAccountEntity());
        secondCapability.setGatewayAccountCredential(credentialOne);
        secondCapability.setReceiveFromPlatformAccount(true);
        secondCapability.setReceiveFromBalanceAccount(true);
        secondCapability.setSendToBalanceAccount(true);
        secondCapability.setSendToTransferInstrument(false);
        secondCapability.setReceivePayments(false);
        adyenAccountCapabilitiesDao.merge(secondCapability);
        
        var result = adyenAccountCapabilitiesDao.findByGatewayAccountCredentialId(credentialIdOne).orElseThrow();
        
        assertThat(result.getGatewayAccountCredential().getId(), is(credentialIdOne));
        assertThat(result.isReceiveFromPlatformAccount(), is(true));
        assertThat(result.isReceiveFromBalanceAccount(), is(true));
        assertThat(result.isSendToBalanceAccount(), is(false));
        assertThat(result.isSendToTransferInstrument(), is(false));
        assertThat(result.isReceivePayments(), is(true));
        
    }
    
    @Test
    void shouldReturnEmptyWhenNoCapabilitiesExistForGatewayAccountCredentialId() {
        var unknownCredentialId = secureRandomLong();
        
        var result = adyenAccountCapabilitiesDao.findByGatewayAccountCredentialId(unknownCredentialId);
        
        assertTrue(result.isEmpty());
    }
}
