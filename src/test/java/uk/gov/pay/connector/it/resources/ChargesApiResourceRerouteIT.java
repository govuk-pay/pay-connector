package uk.gov.pay.connector.it.resources;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.restassured.response.ValidatableResponse;
import jakarta.ws.rs.core.Response.Status;
import org.hamcrest.CoreMatchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import uk.gov.pay.connector.extension.AppWithPostgresAndSqsExtension;
import uk.gov.pay.connector.gateway.PaymentGatewayName;
import uk.gov.pay.connector.gatewayaccount.model.AdyenGatewayAccountRequest;
import uk.gov.pay.connector.gatewayaccount.model.AdyenGatewayAccountRequestFixture;
import uk.gov.pay.connector.gatewayaccount.model.GatewayAccountType;
import uk.gov.pay.connector.it.base.ITestBaseExtension;
import uk.gov.pay.connector.it.dao.DatabaseFixtures;
import uk.gov.pay.connector.paymentinstrument.model.PaymentInstrumentStatus;
import uk.gov.pay.connector.util.AddAgreementParams;
import uk.gov.pay.connector.util.AddPaymentInstrumentParams;
import uk.gov.service.payments.commons.model.AgreementPaymentType;
import uk.gov.service.payments.commons.model.ErrorIdentifier;
import uk.gov.service.payments.commons.model.Source;

import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.dropwizard.testing.ConfigOverride.config;
import static io.restassured.http.ContentType.JSON;
import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;
import static jakarta.ws.rs.core.Response.Status.OK;
import static java.lang.String.format;
import static java.time.temporal.ChronoUnit.MILLIS;
import static java.time.temporal.ChronoUnit.SECONDS;
import static java.util.UUID.randomUUID;
import static org.apache.hc.core5.http.HttpStatus.SC_UNPROCESSABLE_CONTENT;
import static org.exparity.hamcrest.date.ZonedDateTimeMatchers.within;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.core.Is.is;
import static org.hamcrest.text.MatchesPattern.matchesPattern;
import static org.junit.jupiter.params.provider.EnumSource.Mode.EXCLUDE;
import static org.mockito.Mockito.*;
import static uk.gov.pay.connector.charge.model.domain.ChargeStatus.CREATED;
import static uk.gov.pay.connector.client.cardid.model.CardInformationFixture.aCardInformation;
import static uk.gov.pay.connector.common.model.api.ExternalChargeState.EXTERNAL_STARTED;
import static uk.gov.pay.connector.events.model.ResourceType.AGREEMENT;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.AMOUNT;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_AMOUNT_KEY;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_CHARGE_KEY;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_DESCRIPTION_KEY;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_DESCRIPTION_VALUE;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_MESSAGE_KEY;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_REFERENCE_KEY;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_REFERENCE_VALUE;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.JSON_RETURN_URL_KEY;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.RETURN_URL;
import static uk.gov.pay.connector.matcher.ResponseContainsLinkMatcher.containsLink;
import static uk.gov.pay.connector.matcher.ZoneDateTimeAsStringWithinMatcher.isWithin;
import static uk.gov.pay.connector.util.AddAgreementParams.AddAgreementParamsBuilder.anAddAgreementParams;
import static uk.gov.pay.connector.util.AddPaymentInstrumentParams.AddPaymentInstrumentParamsBuilder.anAddPaymentInstrumentParams;
import static uk.gov.pay.connector.util.JsonEncoder.toJson;
import static uk.gov.pay.connector.util.NumberMatcher.isNumber;
import static uk.gov.pay.connector.util.RandomTestDataGeneratorUtils.secureRandomLong;
import static uk.gov.service.payments.commons.model.ErrorIdentifier.CARD_NUMBER_IN_PAYMENT_LINK_REFERENCE_REJECTED;
import static uk.gov.service.payments.commons.model.ErrorIdentifier.NON_HTTPS_RETURN_URL_NOT_ALLOWED_FOR_A_LIVE_ACCOUNT;
import static uk.gov.service.payments.commons.model.Source.CARD_API;
import static uk.gov.service.payments.commons.model.Source.CARD_PAYMENT_LINK;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class ChargesApiResourceRerouteIT {

    @RegisterExtension
    public static AppWithPostgresAndSqsExtension app = new AppWithPostgresAndSqsExtension(
            config("eventQueue.eventQueueEnabled", "true"),
            config("captureProcessConfig.backgroundProcessingEnabled", "true"));

    private String adyenGatewayAccountId;
    private String stripeGatewayAccountId;
    
    private static final String VALID_SERVICE_ID = "valid-service-id";

    @BeforeEach
    void setup() {
        stripeGatewayAccountId = app.givenSetup()
                .body(toJson(Map.of(
                        "service_id", VALID_SERVICE_ID,
                        "type", GatewayAccountType.TEST,
                        "payment_provider", PaymentGatewayName.STRIPE.getName(),
                        "service_name", "my-test-service",
                        "credentials", Map.of(
                                "stripe_account_id", "my_stripe"
                        )
                )))
                .post("/v1/api/accounts")
                .then()
                .log().ifValidationFails()
                .statusCode(201)
                .extract().path("gateway_account_id");

        app.givenSetup()
                .body(toJson(Map.of(
                        "op", "replace",
                        "path", "disabled",
                        "value", true
                )))
                .patch("/v1/api/accounts/" + stripeGatewayAccountId)
                .then()
                .statusCode(200);

        adyenGatewayAccountId = app.givenSetup()
                .body(toJson(Map.of(
                        "service_id", VALID_SERVICE_ID,
                        "type", GatewayAccountType.TEST,
                        "payment_provider", PaymentGatewayName.ADYEN.getName(),
                        "service_name", "my-test-service-name",
                        "credentials", Map.of(
                                "legal_entity_id", "LEM0000000000000001",
                                "store_id", "ST00000000000000000000001",
                                "account_holder_id", "AH3227C223222H5J4DCLW9VBV",
                                "balance_account_id", "BA0000000000000000000001"
                        )
                )))
                .post("/v1/api/accounts")
                .then()
                .log().ifValidationFails()
                .statusCode(201)
                .extract().path("gateway_account_id");

    }

    @Nested
    class ByGatewayAccountId {

        @Test
        void should_create_charge_and_retrieve_details_successfully() {
            ValidatableResponse response = app.givenSetup()
                    .body(toJson(Map.of(
                            "amount", 6234L,
                            "reference", "Test reference",
                            "description", "Test description",
                            "email", "test@example.com",
                            "return_url", "http://service.local/success-page/",
                            "language", "cy",
                            "metadata", Map.of(),
                            "source", CARD_API)
                    ))
                    .post(format("/v1/api/accounts/%s/charges", adyenGatewayAccountId))
                    .then()
                    .statusCode(Status.CREATED.getStatusCode())
                    .body("charge_id", is(notNullValue()))
                    .body("amount", isNumber(6234L))
                    .body("reference", is("Test reference"))
                    .body("description", is("Test description"))
                    .body("payment_provider", is("adyen"))
                    .body("return_url", is("http://service.local/success-page/"))
                    .body("email", is("test@example.com"))
                    .body("language", is("cy"))
                    .body("$", not(hasKey("metadata")))
                    .body("delayed_capture", is(false))
                    .body("moto", is(false))
                    .body("state.status", is(CREATED.toExternal().getStatus()))
                    .body("corporate_card_surcharge", is(nullValue()))
                    .body("total_amount", is(nullValue()))
                    .body("containsKey('card_details')", is(false))
                    .body("containsKey('gateway_account')", is(false))
                    .body("refund_summary.amount_submitted", is(0))
                    .body("refund_summary.amount_available", isNumber(6234L))
                    .body("refund_summary.status", is("pending"))
                    .body("settlement_summary.capture_submit_time", nullValue())
                    .body("settlement_summary.captured_time", nullValue())
                    .body("created_date", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(.\\d{1,3})?Z"))
                    .body("created_date", isWithin(10, SECONDS))
                    .body("authorisation_mode", is("web"))
                    .body("containsKey('card_details')", is(false))
                    .contentType(JSON);

            String testChargeId = response.extract().path("charge_id");
            String documentLocation = expectedChargeLocationFor(adyenGatewayAccountId, testChargeId);
            String chargeTokenId = app.getDatabaseTestHelper().getChargeTokenByExternalChargeId(testChargeId);

            response.header("Location", is(documentLocation))
                    .body("links", hasSize(4))
                    .body("links", containsLink("self", "GET", documentLocation))
                    .body("links", containsLink("refunds", "GET", documentLocation + "/refunds"))
                    .body("links", containsLink("next_url", "GET", "https://card.frontend.test/secure/" + chargeTokenId))
                    .body("links", containsLink("next_url_post", "POST", "https://card.frontend.test/secure",
                            "application/x-www-form-urlencoded", Map.of("chargeTokenId", chargeTokenId)));

            Map<String, Object> charge = app.getDatabaseTestHelper().getChargeByExternalId(testChargeId);
            assertThat(CARD_API.toString(), equalTo(charge.get("source")));

            ValidatableResponse getChargeResponse = app.givenSetup()
                    .get(format("/v1/api/accounts/%s/charges/%s", adyenGatewayAccountId, testChargeId))
                    .then()
                    .statusCode(OK.getStatusCode())
                    .contentType(JSON)
                    .body("charge_id", is(notNullValue()))
                    .body("amount", isNumber(6234L))
                    .body("reference", is("Test reference"))
                    .body("description", is("Test description"))
                    .body("payment_provider", is("adyen"))
                    .body("return_url", is("http://service.local/success-page/"))
                    .body("email", is("test@example.com"))
                    .body("language", is("cy"))
                    .body("$", not(hasKey("metadata")))
                    .body("delayed_capture", is(false))
                    .body("moto", is(false))
                    .body("state.status", is(CREATED.toExternal().getStatus()))
                    .body("corporate_card_surcharge", is(nullValue()))
                    .body("total_amount", is(nullValue()))
                    .body("containsKey('card_details')", is(false))
                    .body("containsKey('gateway_account')", is(false))
                    .body("settlement_summary.capture_submit_time", nullValue())
                    .body("settlement_summary.captured_time", nullValue())
                    .body("refund_summary.amount_submitted", is(0))
                    .body("refund_summary.amount_available", isNumber(AMOUNT))
                    .body("refund_summary.status", is("pending"))
                    .body("agreement_payment_type", is(nullValue()));

            // Reload the charge token as it should have changed
            String newChargeTokenId = app.getDatabaseTestHelper().getChargeTokenByExternalChargeId(testChargeId);

            getChargeResponse
                    .body("links", hasSize(4))
                    .body("links", containsLink("self", "GET", documentLocation))
                    .body("links", containsLink("refunds", "GET", documentLocation + "/refunds"))
                    .body("links", containsLink("next_url", "GET", "https://card.frontend.test/secure/" + newChargeTokenId))
                    .body("links", containsLink("next_url_post", "POST", "https://card.frontend.test/secure",
                            "application/x-www-form-urlencoded", Map.of("chargeTokenId", newChargeTokenId)));


            String expectedGatewayAccountCredentialId = app.getDatabaseTestHelper().getGatewayAccountCredentialsForAccount(Long.parseLong(adyenGatewayAccountId)).getFirst().get("id").toString();
            String actualGatewayAccountCredentialId = app.getDatabaseTestHelper().getChargeByExternalId(testChargeId).get("gateway_account_credential_id").toString();

            assertThat(actualGatewayAccountCredentialId, is(expectedGatewayAccountCredentialId));
        }
    }

    private List<Message> readMessagesFromEventQueue() {
        SqsClient sqsClient = app.getInstanceFromGuiceContainer(SqsClient.class);

        ReceiveMessageRequest receiveMessageRequest = ReceiveMessageRequest.builder()
                .queueUrl(app.getEventQueueUrl())
                .messageAttributeNames("All")
                .waitTimeSeconds(1)
                .maxNumberOfMessages(10)
                .build();


        ReceiveMessageResponse receiveMessageResult = sqsClient.receiveMessage(receiveMessageRequest);

        return receiveMessageResult.messages();
    }

    private String expectedChargeLocationFor(String accountId, String chargeId) {
        return "https://localhost:" + app.getLocalPort() + "/v1/api/accounts/{accountId}/charges/{chargeId}"
                .replace("{accountId}", accountId)
                .replace("{chargeId}", chargeId);
    }
    
    private String createLiveWorldpayAccount() {
        return app.givenSetup()
                .body(toJson(Map.of(
                        "service_id", "a-service-id",
                        "type", GatewayAccountType.LIVE,
                        "payment_provider", PaymentGatewayName.WORLDPAY.getName(),
                        "service_name", "my-test-service-name"
                )))
                .post("/v1/api/accounts")
                .then()
                .statusCode(201)
                .extract().path("gateway_account_id");
    }
}
