package com.manacommunity.api.pet.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.pet.entity.Pet;
import com.manacommunity.api.pet.entity.PetVaccination;
import com.manacommunity.api.pet.repository.PetRepository;
import com.manacommunity.api.pet.repository.PetVaccinationRepository;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Vaccination history for pets, reminders to their owners, and the office's view of who is due. */
@Slf4j
@Service
@RequiredArgsConstructor
public class PetHealthService {

    static final int REMIND_DAYS_AHEAD = 14;
    static final int REMIND_AGAIN_AFTER_DAYS = 7;
    static final int DUE_SOON_DAYS = 30;

    private final PetRepository pets;
    private final PetVaccinationRepository vaccinations;
    private final UnifiedNotificationService notifications;

    public record Input(String vaccineName, String givenOn, String nextDueOn, String vetName, String certificateUrl) {
    }

    public record PetStatus(Long petId, String petName, String species, String ownerName, String ownerFlat,
                            LocalDate vaccineExpiryDate, String state) {
    }

    public record Overview(int totalPets, int upToDate, int dueSoon, int overdue, int noRecord, List<PetStatus> needingAttention) {
    }

    @Transactional(readOnly = true)
    public List<PetVaccination> history(AppUser user, Long petId) {
        Pet pet = visible(user, petId);
        return vaccinations.findByPetIdOrderByGivenOnDesc(pet.getId());
    }

    @Transactional
    public PetVaccination add(AppUser user, Long petId, Input input, LocalDate today) {
        Pet pet = visible(user, petId);
        if (input.vaccineName() == null || input.vaccineName().isBlank()) {
            throw new InvalidInputException("Say which vaccine was given.");
        }
        LocalDate given = date(input.givenOn(), "given");
        if (given.isAfter(today)) {
            throw new InvalidInputException("The vaccination date cannot be in the future.");
        }
        LocalDate next = input.nextDueOn() == null || input.nextDueOn().isBlank() ? null : date(input.nextDueOn(), "next due");
        if (next != null && !next.isAfter(given)) {
            throw new InvalidInputException("The next dose must be due after this one was given.");
        }
        String certificate = input.certificateUrl() == null || input.certificateUrl().isBlank() ? null : input.certificateUrl().trim();
        if (certificate != null && !(certificate.startsWith("https://") || certificate.startsWith("/")) || (certificate != null && certificate.contains(" "))) {
            throw new InvalidInputException("The certificate must be an uploaded file.");
        }
        PetVaccination saved = vaccinations.save(PetVaccination.builder()
                .petId(pet.getId()).communityId(pet.getCommunity().getId()).vaccineName(input.vaccineName().trim())
                .givenOn(given).nextDueOn(next).vetName(blank(input.vetName())).certificateUrl(certificate)
                .recordedBy(user.getFullName()).createdAt(LocalDateTime.now()).build());
        refresh(pet);
        return saved;
    }

    @Transactional
    public void delete(AppUser user, Long petId, Long vaccinationId) {
        Pet pet = visible(user, petId);
        PetVaccination record = vaccinations.findById(vaccinationId).filter(v -> v.getPetId().equals(pet.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("PetVaccination", vaccinationId));
        vaccinations.delete(record);
        refresh(pet);
    }

    /** The pet's flags follow its records: vaccinated once any is on file; due on the soonest next dose. */
    void refresh(Pet pet) {
        List<PetVaccination> all = vaccinations.findByPetIdOrderByGivenOnDesc(pet.getId());
        pet.setVaccinated(!all.isEmpty());
        pet.setVaccineExpiryDate(soonestDue(all));
        pet.setLastVaccineReminderOn(null);
        pets.save(pet);
    }

    /** The earliest next dose among the most recent shot of each vaccine. */
    static LocalDate soonestDue(List<PetVaccination> all) {
        Map<String, PetVaccination> latest = new HashMap<>();
        for (PetVaccination v : all) {
            latest.merge(v.getVaccineName().toLowerCase(Locale.ROOT), v, (a, b) -> a.getGivenOn().isBefore(b.getGivenOn()) ? b : a);
        }
        return latest.values().stream().map(PetVaccination::getNextDueOn).filter(d -> d != null).min(Comparator.naturalOrder()).orElse(null);
    }

    static String stateOf(Pet pet, LocalDate today) {
        if (pet.getVaccineExpiryDate() == null) {
            return pet.isVaccinated() ? "UP_TO_DATE" : "NO_RECORD";
        }
        if (pet.getVaccineExpiryDate().isBefore(today)) {
            return "OVERDUE";
        }
        return pet.getVaccineExpiryDate().isAfter(today.plusDays(DUE_SOON_DAYS)) ? "UP_TO_DATE" : "DUE_SOON";
    }

    @Transactional(readOnly = true)
    public Overview overview(AppUser staff, LocalDate today) {
        CommunityStaff.require(staff);
        Long communityId = CommunityStaff.communityOf(staff);
        int upToDate = 0;
        int dueSoon = 0;
        int overdue = 0;
        int none = 0;
        List<PetStatus> attention = new ArrayList<>();
        List<Pet> active = pets.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, "ACTIVE");
        for (Pet pet : active) {
            String state = stateOf(pet, today);
            switch (state) {
                case "UP_TO_DATE" -> upToDate++;
                case "DUE_SOON" -> dueSoon++;
                case "OVERDUE" -> overdue++;
                default -> none++;
            }
            if (!state.equals("UP_TO_DATE")) {
                attention.add(new PetStatus(pet.getId(), pet.getName(), pet.getSpecies(),
                        pet.getOwner() == null ? null : pet.getOwner().getFullName(),
                        pet.getOwner() == null ? null : pet.getOwner().getFlatNo(), pet.getVaccineExpiryDate(), state));
            }
        }
        attention.sort(Comparator.comparing((PetStatus s) -> switch (s.state()) {
            case "OVERDUE" -> 0;
            case "DUE_SOON" -> 1;
            default -> 2;
        }).thenComparing(s -> s.vaccineExpiryDate() == null ? LocalDate.MAX : s.vaccineExpiryDate()));
        return new Overview(active.size(), upToDate, dueSoon, overdue, none, attention);
    }

    @Scheduled(cron = "${app.pets.vaccine-reminder-cron:0 0 9 * * *}")
    public void remindDaily() {
        remind(LocalDate.now());
    }

    /** Tells owners whose pet's vaccination is due within two weeks or already past, at most once a week. */
    @Transactional
    public int remind(LocalDate today) {
        int sent = 0;
        for (Pet pet : pets.findByStatusAndVaccineExpiryDateLessThanEqual("ACTIVE", today.plusDays(REMIND_DAYS_AHEAD))) {
            if (pet.getOwner() == null || (pet.getLastVaccineReminderOn() != null
                    && pet.getLastVaccineReminderOn().isAfter(today.minusDays(REMIND_AGAIN_AFTER_DAYS)))) {
                continue;
            }
            boolean past = pet.getVaccineExpiryDate().isBefore(today);
            try {
                notifications.orchestrate(UnifiedNotificationRequest.builder()
                        .recipientUserId(pet.getOwner().getId())
                        .category(NotificationCategory.GENERAL)
                        .priority(past ? NotificationPriority.HIGH : NotificationPriority.NORMAL)
                        .title(past ? pet.getName() + "'s vaccination is overdue" : pet.getName() + "'s vaccination is due soon")
                        .body(pet.getName() + "'s vaccination " + (past ? "was due on " : "is due on ") + pet.getVaccineExpiryDate()
                                + ". Please book the vet and add the new vaccination record in the app.")
                        .build());
                pet.setLastVaccineReminderOn(today);
                pets.save(pet);
                sent++;
            } catch (RuntimeException e) {
                log.warn("Could not remind the owner of pet {}: {}", pet.getId(), e.getMessage());
            }
        }
        return sent;
    }

    private Pet visible(AppUser user, Long petId) {
        Pet pet = pets.findById(petId).orElseThrow(() -> new ResourceNotFoundException("Pet", petId));
        boolean owner = pet.getOwner() != null && pet.getOwner().getId().equals(user.getId());
        boolean sameSocietyStaff = CommunityStaff.is(user) && user.getCommunity() != null && pet.getCommunity() != null
                && user.getCommunity().getId().equals(pet.getCommunity().getId());
        if (!owner && !sameSocietyStaff) {
            throw new ResourceNotFoundException("Pet", petId);
        }
        return pet;
    }

    private static LocalDate date(String value, String what) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidInputException("Give the " + what + " date as yyyy-mm-dd.");
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // Kept for tests that need to know how a pet reads on a given day.
    static Optional<String> describe(Pet pet, LocalDate today) {
        return Optional.of(stateOf(pet, today));
    }
}
