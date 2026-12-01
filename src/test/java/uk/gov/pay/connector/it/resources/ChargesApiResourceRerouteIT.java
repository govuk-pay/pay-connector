package uk.gov.pay.connector.it.resources;

import io.restassured.response.ValidatableResponse;
import jakarta.ws.rs.core.Response.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import uk.gov.pay.connector.extension.AppWithPostgresAndSqsExtension;
import uk.gov.pay.connector.gateway.PaymentGatewayName;
import uk.gov.pay.connector.gatewayaccount.model.GatewayAccountType;

import java.util.List;
import java.util.Map;

import static io.dropwizard.testing.ConfigOverride.config;
import static io.restassured.http.ContentType.JSON;
import static jakarta.ws.rs.core.Response.Status.OK;
import static java.lang.String.format;
import static java.time.temporal.ChronoUnit.SECONDS;
import static org.exparity.hamcrest.date.ZonedDateTimeMatchers.within;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.core.Is.is;
import static org.hamcrest.text.MatchesPattern.matchesPattern;
import static uk.gov.pay.connector.charge.model.domain.ChargeStatus.CREATED;
import static uk.gov.pay.connector.gateway.PaymentGatewayName.STRIPE;
import static uk.gov.pay.connector.it.base.ITestBaseExtension.AMOUNT;
import static uk.gov.pay.connector.matcher.ResponseContainsLinkMatcher.containsLink;
import static uk.gov.pay.connector.matcher.ZoneDateTimeAsStringWithinMatcher.isWithin;
import static uk.gov.pay.connector.util.JsonEncoder.toJson;
import static uk.gov.pay.connector.util.NumberMatcher.isNumber;
import static uk.gov.pay.connector.util.RandomTestDataGeneratorUtils.secureRandomLong;
import static uk.gov.service.payments.commons.model.Source.CARD_API;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class ChargesApiResourceRerouteIT {

    @RegisterExtension
    public static AppWithPostgresAndSqsExtension app = new AppWithPostgresAndSqsExtension(
            config("eventQueue.eventQueueEnabled", "true"),
            config("captureProcessConfig.backgroundProcessingEnabled", "true"));

    private String gatewayAccountId;
    private static final String VALID_SERVICE_ID = "valid-service-id";

    @BeforeEach
    void setup() {
        gatewayAccountId = app.givenSetup()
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

        app.getDatabaseTestHelper().retireGatewayAccountCredentials(Long.parseLong(gatewayAccountId));

        app.givenSetup()
                .body(toJson(Map.of(
                        "payment_provider", PaymentGatewayName.ADYEN.getName(),
                        "credentials", Map.of(
                                "legal_entity_id", "LEM0000000000000001",
                                "store_id", "ST00000000000000000000001",
                                "account_holder_id", "AH3227C223222H5J4DCLW9VBV",
                                "balance_account_id", "BA0000000000000000000001"
                        )
                )))
                .post("/v1/api/accounts/" + gatewayAccountId + "/credentials")
                .then()
                .log().ifValidationFails()
                .statusCode(200);
        
//        app.getDatabaseTestHelper().getGatewayAccountCredentials(Long.parseLong(gatewayAccountId));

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
                    .post(format("/v1/api/accounts/%s/charges", gatewayAccountId))
                    .then()
                    .statusCode(Status.CREATED.getStatusCode())
                    .body("charge_id", is(notNullValue()))
                    .body("amount", isNumber(6234L))
                    .body("reference", is("Test reference"))
                    .body("description", is("Test description"))
                    .body("payment_provider", is("stripe"))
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
            String documentLocation = expectedChargeLocationFor(gatewayAccountId, testChargeId);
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
                    .get(format("/v1/api/accounts/%s/charges/%s", gatewayAccountId, testChargeId))
                    .then()
                    .statusCode(OK.getStatusCode())
                    .contentType(JSON)
                    .body("charge_id", is(notNullValue()))
                    .body("amount", isNumber(6234L))
                    .body("reference", is("Test reference"))
                    .body("description", is("Test description"))
                    .body("payment_provider", is("stripe"))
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


            String expectedGatewayAccountCredentialId = app.getDatabaseTestHelper().getGatewayAccountCredentialsForAccount(Long.parseLong(gatewayAccountId)).stream()
                    .filter(row -> "stripe".equals(row.get("payment_provider")))
                    .findFirst().get().get("id").toString();
            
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
}
