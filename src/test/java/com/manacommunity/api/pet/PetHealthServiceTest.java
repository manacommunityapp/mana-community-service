package com.manacommunity.api.pet;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.gate.ops.GateTestUsers;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.pet.entity.Pet;
import com.manacommunity.api.pet.entity.PetVaccination;
import com.manacommunity.api.pet.repository.PetRepository;
import com.manacommunity.api.pet.repository.PetVaccinationRepository;
import com.manacommunity.api.pet.service.PetHealthService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PetHealthServiceTest {

    private final PetRepository pets = mock(PetRepository.class);
    private final PetVaccinationRepository vaccinations = mock(PetVaccinationRepository.class);
    private final UnifiedNotificationService notifications = mock(UnifiedNotificationService.class);
    private final PetHealthService service = new PetHealthService(pets, vaccinations, notifications);
    private final LocalDate today = LocalDate.of(2026, 12, 7);
    private final AppUser owner = GateTestUsers.user(1, "RESIDENT", 5);
    private final AppUser office = GateTestUsers.user(2, "ADMIN", 5);
    private final List<PetVaccination> stored = new ArrayList<>();

    private Pet pet(long id, AppUser who, LocalDate expiry, boolean vaccinated) {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(5L);
        return Pet.builder().id(id).community(community).owner(who).name("Max").species("DOG")
                .vaccineExpiryDate(expiry).vaccinated(vaccinated).status("ACTIVE").build();
    }

    private void wire(Pet pet) {
        when(pets.findById(pet.getId())).thenReturn(Optional.of(pet));
        when(pets.save(any())).thenAnswer(call -> call.getArgument(0));
        when(vaccinations.save(any())).thenAnswer(call -> {
            PetVaccination v = call.getArgument(0);
            v.setId((long) stored.size() + 1);
            stored.add(v);
            return v;
        });
        when(vaccinations.findByPetIdOrderByGivenOnDesc(pet.getId())).thenAnswer(call ->
                stored.stream().sorted((a, b) -> b.getGivenOn().compareTo(a.getGivenOn())).toList());
    }

    @Test
    @DisplayName("recording a vaccination marks the pet vaccinated and due on the soonest next dose of any vaccine")
    void recordingUpdatesPet() {
        Pet max = pet(10, owner, null, false);
        wire(max);
        service.add(owner, 10L, new PetHealthService.Input("Rabies", "2026-06-01", "2027-06-01", "Dr Rao", null), today);
        service.add(owner, 10L, new PetHealthService.Input("DHPP", "2026-09-01", "2026-12-20", null, "https://files.example/c.pdf"), today);
        assertThat(max.isVaccinated()).isTrue();
        assertThat(max.getVaccineExpiryDate()).isEqualTo(LocalDate.of(2026, 12, 20));

        service.add(owner, 10L, new PetHealthService.Input("dhpp", "2026-12-05", "2027-12-05", null, null), today);
        assertThat(max.getVaccineExpiryDate()).isEqualTo(LocalDate.of(2027, 6, 1));
        assertThat(service.history(owner, 10L)).hasSize(3);
    }

    @Test
    @DisplayName("refused: no vaccine name, a future date, a next dose before the shot, a link that is not an upload")
    void refusals() {
        Pet max = pet(10, owner, null, false);
        wire(max);
        assertThatThrownBy(() -> service.add(owner, 10L, new PetHealthService.Input(" ", "2026-06-01", null, null, null), today))
                .hasMessageContaining("which vaccine");
        assertThatThrownBy(() -> service.add(owner, 10L, new PetHealthService.Input("Rabies", "2026-12-08", null, null, null), today))
                .hasMessageContaining("future");
        assertThatThrownBy(() -> service.add(owner, 10L, new PetHealthService.Input("Rabies", "2026-06-01", "2026-05-01", null, null), today))
                .hasMessageContaining("after this one");
        assertThatThrownBy(() -> service.add(owner, 10L, new PetHealthService.Input("Rabies", "2026-06-01", null, null, "javascript:x"), today))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("only the owner or society staff see a pet's records; a neighbour does not")
    void visibility() {
        Pet max = pet(10, owner, null, false);
        wire(max);
        AppUser neighbour = GateTestUsers.user(3, "RESIDENT", 5);
        AppUser outsideStaff = GateTestUsers.user(4, "ADMIN", 99);
        assertThatThrownBy(() -> service.history(neighbour, 10L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.history(outsideStaff, 10L)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(service.history(office, 10L)).isEmpty();
    }

    @Test
    @DisplayName("the office sees counts and who to chase: overdue first, then due soon, then no record")
    void overview() {
        Pet overdue = pet(1, owner, today.minusDays(3), true);
        Pet soon = pet(2, owner, today.plusDays(10), true);
        Pet fine = pet(3, owner, today.plusDays(200), true);
        Pet none = pet(4, owner, null, false);
        when(pets.findByCommunityIdAndStatusOrderByCreatedAtDesc(5L, "ACTIVE")).thenReturn(List.of(fine, none, soon, overdue));

        PetHealthService.Overview view = service.overview(office, today);
        assertThat(view.totalPets()).isEqualTo(4);
        assertThat(view.upToDate()).isEqualTo(1);
        assertThat(view.dueSoon()).isEqualTo(1);
        assertThat(view.overdue()).isEqualTo(1);
        assertThat(view.noRecord()).isEqualTo(1);
        assertThat(view.needingAttention()).extracting(PetHealthService.PetStatus::state).containsExactly("OVERDUE", "DUE_SOON", "NO_RECORD");
        assertThatThrownBy(() -> service.overview(owner, today)).hasMessageContaining("staff");
    }

    @Test
    @DisplayName("owners are reminded when a vaccination is within two weeks or past, and not again for a week")
    void reminders() {
        Pet due = pet(1, owner, today.plusDays(5), true);
        Pet recentlyReminded = pet(2, owner, today.plusDays(5), true);
        recentlyReminded.setLastVaccineReminderOn(today.minusDays(3));
        Pet past = pet(3, owner, today.minusDays(40), true);
        past.setLastVaccineReminderOn(today.minusDays(8));
        when(pets.findByStatusAndVaccineExpiryDateLessThanEqual("ACTIVE", today.plusDays(14))).thenReturn(List.of(due, recentlyReminded, past));
        when(pets.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThat(service.remind(today)).isEqualTo(2);
        verify(notifications, times(2)).orchestrate(any());
        assertThat(due.getLastVaccineReminderOn()).isEqualTo(today);
        assertThat(recentlyReminded.getLastVaccineReminderOn()).isEqualTo(today.minusDays(3));

        assertThat(service.remind(today)).isZero();
        verify(notifications, times(2)).orchestrate(any());
        verify(pets, never()).delete(any());
    }
}
