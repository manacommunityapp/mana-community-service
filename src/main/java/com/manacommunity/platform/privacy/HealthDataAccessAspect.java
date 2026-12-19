package com.manacommunity.platform.privacy;

import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collection;
import java.util.List;

/**
 * AOP aspect that intercepts {@link HealthDataAccess}-annotated service methods
 * and records who saw whose records in {@code health_data_access_log}.
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class HealthDataAccessAspect {

    private final HealthDataAccessLogger accessLogger;

    @Around("@annotation(healthDataAccess)")
    public Object logAccess(ProceedingJoinPoint pjp,
                            HealthDataAccess healthDataAccess) throws Throwable {
        Object result = pjp.proceed();

        // Log after successful proceed — don't block exceptions from propagating
        try {
            List<PatientRecord> seen = records(result);
            Long accessorId = currentUserId();
            if (accessorId == null && !seen.isEmpty()) {
                log.warn("HealthDataAccessAspect: {} read with nobody signed in, not logged", healthDataAccess.recordType());
            } else if (!seen.isEmpty()) {
                accessLogger.log(accessorId, seen, healthDataAccess.recordType(), healthDataAccess.purpose(), clientIp());
            }
        } catch (Exception e) {
            log.warn("HealthDataAccessAspect: logging failed: {}", e.getMessage());
        }

        return result;
    }

    /** What was actually shown: a society-wide list names many patients, and each of them is logged. */
    private static List<PatientRecord> records(Object result) {
        Collection<?> all = result instanceof Collection<?> many ? many
                : result == null ? List.of() : List.of(result);
        return all.stream().filter(PatientRecord.class::isInstance).map(PatientRecord.class::cast)
                .filter(record -> record.getPatientUserId() != null).toList();
    }

    private static Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal user ? user.getId() : null;
    }

    private String clientIp() {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
            HttpServletRequest req = attrs.getRequest();
            String xff = req.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                int comma = xff.indexOf(',');
                return (comma > 0 ? xff.substring(0, comma) : xff).trim();
            }
            return req.getRemoteAddr();
        } catch (Exception e) {
            return null;
        }
    }
}
