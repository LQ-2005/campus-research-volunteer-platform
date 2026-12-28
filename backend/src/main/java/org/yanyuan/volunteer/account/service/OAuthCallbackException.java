package org.yanyuan.volunteer.account.service;

public final class OAuthCallbackException extends RuntimeException {
    private final int status;
    private final String code;
    private OAuthCallbackException(int status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }
    public int status() { return status; }
    public String code() { return code; }
    public static OAuthCallbackException failed() { return new OAuthCallbackException(401, "OAUTH_FAILED"); }
    public static OAuthCallbackException timeout() { return new OAuthCallbackException(504, "OAUTH_TIMEOUT"); }
    public static OAuthCallbackException unavailable() { return new OAuthCallbackException(503, "SERVICE_UNAVAILABLE"); }
}
