package com.manacommunity.api.rbac.presets;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What the read-only roles may do. A view-only admin can look at anything their permissions allow but change and
 * download nothing; an auditor is the same, except that accounting files may be downloaded.
 */
public final class ReadOnlyPolicy {

    public static final String VIEW_ONLY_ADMIN = "VIEW_ONLY_ADMIN";
    public static final String AUDITOR = "AUDITOR";
    public static final Set<String> READ_ONLY_ROLES = Set.of("ROLE_" + VIEW_ONLY_ADMIN, "ROLE_" + AUDITOR);

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");
    private static final List<String> STILL_ALLOWED_TO_POST = List.of("/api/auth/");
    private static final List<String> ACCOUNTING = List.of("/api/finance", "/api/accounting", "/api/cfbos", "/api/billing",
            "/api/expenses", "/api/audit", "/api/budget", "/api/ledger", "/api/gst", "/api/tds");
    private static final Pattern DOWNLOAD_SEGMENT =
            Pattern.compile("(^|/)(export|download|print|pdf|csv|xlsx|xls|zip|backup)([-_./?]|$)");
    private static final Pattern DOWNLOAD_FILE = Pattern.compile("\\.(pdf|csv|xlsx|xls|zip)$");
    /** Addresses that hand out a file without saying so in their name. */
    private static final List<Pattern> OTHER_DOWNLOADS = List.of(
            Pattern.compile("^/api/finance/maintenance/bills/statement/?$"),
            Pattern.compile("^/api/calendar/ics/?$"),
            Pattern.compile("^/api/vendor/documents/[^/]+/file/?$"),
            Pattern.compile("^/api/events/reports/jobs/[^/]+/?$"));
    private static final Set<String> FILE_FORMATS = Set.of("pdf", "csv", "xlsx", "xls", "zip");

    private ReadOnlyPolicy() {
    }

    public record Verdict(boolean allowed, String reason) {
        static Verdict yes() {
            return new Verdict(true, null);
        }

        static Verdict no(String reason) {
            return new Verdict(false, reason);
        }
    }

    public static boolean isReadOnly(java.util.Collection<String> authorities) {
        return authorities.stream().anyMatch(READ_ONLY_ROLES::contains) && !authorities.contains("ROLE_SUPER_ADMIN");
    }

    /** @param auditor true if the read-only role is the auditor's, which may download accounting files */
    public static Verdict check(String method, String path, boolean auditor) {
        return check(method, path, auditor, null);
    }

    /** @param format the request's {@code format} parameter, which turns some views into a file */
    public static Verdict check(String method, String path, boolean auditor, String format) {
        String lower = path == null ? "" : path.toLowerCase(Locale.ROOT);
        if (!READS.contains(method.toUpperCase(Locale.ROOT))) {
            return STILL_ALLOWED_TO_POST.stream().anyMatch(lower::startsWith)
                    ? Verdict.yes() : Verdict.no("Your role can view information but not change it.");
        }
        boolean download = DOWNLOAD_SEGMENT.matcher(lower).find() || DOWNLOAD_FILE.matcher(lower).find()
                || OTHER_DOWNLOADS.stream().anyMatch(p -> p.matcher(lower).find())
                || (format != null && FILE_FORMATS.contains(format.trim().toLowerCase(Locale.ROOT)));
        if (download && !(auditor && ACCOUNTING.stream().anyMatch(lower::startsWith))) {
            return Verdict.no("Your role can view information but not download it.");
        }
        return Verdict.yes();
    }
}
