package com.trustdesk.api.auth;

/** Dùng chung một thông báo cho sai email và sai mật khẩu, để không lộ email nào đã đăng ký. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
}
