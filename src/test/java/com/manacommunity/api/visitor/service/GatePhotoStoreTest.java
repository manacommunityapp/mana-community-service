package com.manacommunity.api.visitor.service;

import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.storage.StoredFileDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.multipart.MultipartFile;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GatePhotoStoreTest {

    private static final String PHOTO = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(new byte[]{1, 2, 3});

    private final FileStorageService files = mock(FileStorageService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<FileStorageService> provider = mock(ObjectProvider.class);
    private final GatePhotoStore store = new GatePhotoStore(provider);

    @BeforeEach
    void setUp() {
        when(provider.getIfAvailable()).thenReturn(files);
    }

    @Test
    void aPhotoGoesToFileStorageAndOnlyItsAddressIsKept() throws Exception {
        when(files.store(any(MultipartFile.class), eq(5L), anyString()))
                .thenReturn(new StoredFileDto(9L, "/api/files/9", "x", "image/jpeg", 3L));

        assertThat(store.keep(PHOTO, 5L)).isEqualTo("/api/files/9");

        ArgumentCaptor<MultipartFile> sent = ArgumentCaptor.forClass(MultipartFile.class);
        verify(files).store(sent.capture(), eq(5L), anyString());
        assertThat(sent.getValue().getOriginalFilename()).startsWith(GatePhotoStore.NAME_PREFIX).endsWith(".jpeg");
        assertThat(sent.getValue().getBytes()).containsExactly(1, 2, 3);
    }

    @Test
    void aGuestIsStillAdmittedWhenStorageFails() {
        when(files.store(any(MultipartFile.class), eq(5L), anyString())).thenThrow(new IllegalStateException("down"));

        assertThat(store.keep(PHOTO, 5L)).isEqualTo(PHOTO);
    }

    @Test
    void onlyPicturesAreAccepted() {
        assertThatThrownBy(() -> store.keep("data:text/html;base64,PGI+", 5L))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(files);
    }

    @Test
    void anAddressAlreadyStoredIsLeftAlone() {
        assertThat(store.keep("/api/files/9", 5L)).isEqualTo("/api/files/9");
        verifyNoInteractions(files);
    }
}
