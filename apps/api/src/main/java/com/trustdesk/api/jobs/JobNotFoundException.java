package com.trustdesk.api.jobs;

import com.trustdesk.api.common.NotFoundException;

public class JobNotFoundException extends NotFoundException {

    public JobNotFoundException(Long id) {
        super("Draft job " + id + " not found");
    }
}
