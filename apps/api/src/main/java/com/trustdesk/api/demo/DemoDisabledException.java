package com.trustdesk.api.demo;

import com.trustdesk.api.common.NotFoundException;

/** Máy chủ này không bật demo (trustdesk.demo.enabled=false). */
public class DemoDisabledException extends NotFoundException {

    public DemoDisabledException() {
        super("The demo is not enabled on this server");
    }
}
