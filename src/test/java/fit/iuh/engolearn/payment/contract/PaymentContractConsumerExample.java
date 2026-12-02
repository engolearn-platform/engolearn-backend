package fit.iuh.engolearn.payment.contract;

import fit.iuh.engolearn.payment.contract.event.PaymentRefundSucceededEvent;
import fit.iuh.engolearn.payment.contract.event.PaymentSucceededEvent;
import java.time.Instant;
import java.util.function.Consumer;

final class PaymentContractConsumerExample {

    static void exchangeFacts(
            Consumer<PaymentSucceededEvent> successConsumer, Consumer<PaymentRefundSucceededEvent> refundConsumer) {
        successConsumer.accept(new PaymentSucceededEvent(
                "6af206dd-aa35-499c-8737-ec868e434ea6",
                1,
                Instant.parse("2026-10-29T00:00:00Z"),
                "example-payment",
                "example-purchase-reference",
                "example-user",
                12345L,
                "VND",
                Instant.parse("2026-10-29T00:00:00Z")));
        refundConsumer.accept(new PaymentRefundSucceededEvent(
                "3ab0d158-ea32-41bb-a7bf-24ce8eeccf63",
                1,
                Instant.parse("2026-10-29T01:00:00Z"),
                "example-refund-reference",
                "example-refund",
                "example-payment",
                "example-purchase-reference",
                "example-user",
                Instant.parse("2026-10-29T01:00:00Z")));
    }
}
