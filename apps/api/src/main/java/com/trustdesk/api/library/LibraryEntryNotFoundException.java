package com.trustdesk.api.library;

import com.trustdesk.api.common.NotFoundException;

public class LibraryEntryNotFoundException extends NotFoundException {

    public LibraryEntryNotFoundException(Long id) {
        super("Library entry " + id + " not found");
    }
}
