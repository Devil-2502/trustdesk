package com.trustdesk.api.knowledge;

import com.trustdesk.api.common.NotFoundException;

public class DocumentNotFoundException extends NotFoundException {

    public DocumentNotFoundException(Long id) {
        super("Document " + id + " not found");
    }
}
