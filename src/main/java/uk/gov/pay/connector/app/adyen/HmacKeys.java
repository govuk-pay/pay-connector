package uk.gov.pay.connector.app.adyen;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record HmacKeys(
        @Valid
        @NotNull
        WebhookHmacKeyPair payments,
        @Valid
        @NotNull
        WebhookHmacKeyPair tokens,
        @Valid
        @NotNull
        WebhookHmacKeyPair transfer,
        @Valid
        @NotNull
        WebhookHmacKeyPair balancePlatformReport,
        @Valid
        @NotNull
        WebhookHmacKeyPair balancePlatformBalanceAccount,
        @Valid
        @NotNull
        WebhookHmacKeyPair configuration

) {
    public record WebhookHmacKeyPair(
            @Valid
            @NotNull
            WebhookHmacKeys test,

            @Valid
            @NotNull
            WebhookHmacKeys live
    ) {
    }

}
