package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

public class MatchSubmissionException extends RuntimeException {

    public enum ErrorType {
        BAD_REQUEST,
        CONFLICT,
        PERSISTENCE_ERROR
    }

    private final ErrorType errorType;
    private final String code;

    public MatchSubmissionException(ErrorType errorType, String code, String message) {
        super(message);
        this.errorType = errorType;
        this.code = code;
    }

    public ErrorType getErrorType() {
        return errorType;
    }

    public String getCode() {
        return code;
    }
}

