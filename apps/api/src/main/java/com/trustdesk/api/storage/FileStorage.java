package com.trustdesk.api.storage;

import java.io.InputStream;

/** Nơi lưu file khách upload. Hiện tại là ổ đĩa; sau này có thể thay bằng S3/R2 mà không sửa nơi gọi. */
public interface FileStorage {

    void put(String key, byte[] content);

    InputStream open(String key);

    void delete(String key);
}
