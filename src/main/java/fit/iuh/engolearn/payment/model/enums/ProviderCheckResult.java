package fit.iuh.engolearn.payment.model.enums;

public enum ProviderCheckResult {
    CONFIRMED_SUCCESS,
    CONFIRMED_FAILURE,
    UNRESOLVED,
    API_ERROR,
    MISSING_SIGNATURE,
    INVALID_SIGNATURE,
    CORRELATION_MISMATCH,
    TRANSPORT_ERROR,
    PROCESSING_ERROR
}
