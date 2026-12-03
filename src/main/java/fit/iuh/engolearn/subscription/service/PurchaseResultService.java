package fit.iuh.engolearn.subscription.service;

import fit.iuh.engolearn.shared.messaging.MessageEnvelopeDto;

public interface PurchaseResultService {
    void apply(MessageEnvelopeDto envelope);
}
