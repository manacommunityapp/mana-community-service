package com.manacommunity.api.visitor.service;

import com.manacommunity.api.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the photos guards take at the gate into file storage, so the guest list keeps only an address.
 *
 * <p>Their file names start with {@link #NAME_PREFIX} and sit under {@link #FOLDER}; the file download
 * rules use that to show them only to the gate and the office.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatePhotoStore {

    public static final String NAME_PREFIX = "gate-entry-";
    public static final String FOLDER = "gate-photos";
    static final int MOST_BYTES = 5 * 1024 * 1024;

    private static final Pattern DATA_URL = Pattern.compile("^data:image/(jpeg|jpg|png|webp);base64,(.+)$", Pattern.DOTALL);

    private final ObjectProvider<FileStorageService> storage;

    /**
     * Returns the address to keep for a photo sent by the guard's app. If it cannot be stored, the photo
     * itself is returned, so a guest is never turned away because storage is down.
     */
    public String keep(String photo, Long guardUserId) {
        return keepAs(photo, guardUserId, NAME_PREFIX, FOLDER);
    }

    /** As {@link #keep}, for photos from other modules. The prefix decides who may open the file later. */
    public String keepAs(String photo, Long uploaderId, String namePrefix, String folder) {
        if (photo == null || !photo.startsWith("data:")) {
            return photo;
        }
        Matcher match = DATA_URL.matcher(photo);
        if (!match.matches()) {
            throw new IllegalArgumentException("The photo must be a JPEG, PNG or WebP picture.");
        }
        byte[] bytes;
        try {
            bytes = Base64.getMimeDecoder().decode(match.group(2));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The photo could not be read.");
        }
        if (bytes.length == 0 || bytes.length > MOST_BYTES) {
            throw new IllegalArgumentException("The photo must be under 5 MB.");
        }
        FileStorageService files = storage.getIfAvailable();
        if (files == null) {
            return photo;
        }
        String type = match.group(1).equals("jpg") ? "jpeg" : match.group(1);
        try {
            String id = UUID.randomUUID().toString();
            // A folder per photo, because external storage names files by the time to the millisecond.
            return files.store(new Photo(namePrefix + id + "." + type, "image/" + type, bytes),
                    uploaderId, folder + "/" + id).url();
        } catch (RuntimeException e) {
            log.warn("Could not store a photo; keeping it with its record: {}", e.getMessage());
            return photo;
        }
    }

    /** The decoded picture in the shape file storage accepts. */
    private record Photo(String name, String type, byte[] content) implements MultipartFile {
        @Override
        public String getName() {
            return "photo";
        }

        @Override
        public String getOriginalFilename() {
            return name;
        }

        @Override
        public String getContentType() {
            return type;
        }

        @Override
        public boolean isEmpty() {
            return content.length == 0;
        }

        @Override
        public long getSize() {
            return content.length;
        }

        @Override
        public byte[] getBytes() {
            return content;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(content);
        }

        @Override
        public void transferTo(File destination) throws IOException {
            Files.write(destination.toPath(), content);
        }
    }
}
