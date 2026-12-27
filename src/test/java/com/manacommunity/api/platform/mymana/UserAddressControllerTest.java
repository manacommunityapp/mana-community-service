package com.manacommunity.api.platform.mymana;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserAddressController standalone address book tests")
class UserAddressControllerTest {

    @Mock private UserAddressRepository repository;

    private UserPrincipal principalFor(Long userId) {
        AppUser u = new AppUser();
        u.setId(userId);
        u.setCommunity(null);
        return new UserPrincipal(userId, "u" + userId + "@mana.test", "", List.of(), u);
    }

    @Test
    @DisplayName("Creates independent-house personal address and clears prior defaults")
    void createDefaultAddress_clearsPriorAndSaves() {
        UserAddressController controller = new UserAddressController(repository);
        when(repository.save(any(UserAddress.class))).thenAnswer(inv -> {
            UserAddress a = inv.getArgument(0);
            a.setId(10L);
            return a;
        });

        UserAddressController.AddressRequest req = new UserAddressController.AddressRequest(
                "home", "INDEPENDENT_HOUSE", "Plot 42, Road 3", null, "Near Park",
                "Miyapur", "Hyderabad", "Telangana", "500049",
                new BigDecimal("17.4969000"), new BigDecimal("78.3545000"), true);

        ResponseEntity<UserAddress> res = controller.create(req, principalFor(99L));
        assertEquals(HttpStatus.CREATED, res.getStatusCode());
        verify(repository).clearDefaults(99L);

        ArgumentCaptor<UserAddress> captor = ArgumentCaptor.forClass(UserAddress.class);
        verify(repository).save(captor.capture());
        assertEquals(99L, captor.getValue().getUserId());
        assertEquals("HOME", captor.getValue().getLabel());
        assertEquals(UserAddress.AddressType.INDEPENDENT_HOUSE, captor.getValue().getAddressType());
        assertTrue(captor.getValue().getIsDefault());
    }

    @Test
    @DisplayName("Deleting another user's address throws ResourceNotFoundException (ownership-scoped)")
    void delete_enforcesOwnership() {
        UserAddressController controller = new UserAddressController(repository);
        when(repository.findByIdAndUserId(10L, 100L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> controller.delete(10L, principalFor(100L)));
        verify(repository, never()).delete(any());
    }
}
