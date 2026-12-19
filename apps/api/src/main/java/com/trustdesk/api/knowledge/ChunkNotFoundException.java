package com.trustdesk.api.knowledge;

import com.trustdesk.api.common.NotFoundException;

public class ChunkNotFoundException extends NotFoundException {

    public ChunkNotFoundException(Long id) {
        super("Chunk " + id + " not found");
    }
}
