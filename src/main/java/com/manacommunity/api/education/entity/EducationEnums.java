package com.manacommunity.api.education.entity;

public final class EducationEnums {
    private EducationEnums() {}

    public enum InstitutionType { SCHOOL, PRESCHOOL, COACHING, COLLEGE, UNIVERSITY, OTHER }
    public enum InstitutionStatus { PENDING_VERIFICATION, VERIFIED, REJECTED, SUSPENDED }
    public enum VerificationStatus { PENDING, APPROVED, REJECTED }
    public enum MemberRole { OWNER, ADMIN, PRINCIPAL, TEACHER, FINANCE_OFFICER, TRANSPORT_MANAGER, LIBRARIAN, WARDEN, STAFF }
    public enum MemberStatus { ACTIVE, INVITED, SUSPENDED }
    public enum BranchStatus { ACTIVE, INACTIVE }
    public enum AcademicYearStatus { PLANNED, ACTIVE, COMPLETED }
    public enum AdmissionStatus { APPLIED, ADMITTED, REJECTED, WITHDRAWN, TRANSFERRED, GRADUATED }
    public enum EnrollmentStatus { ACTIVE, TRANSFERRED, WITHDRAWN, COMPLETED }
    public enum CurriculumStatus { DRAFT, PUBLISHED, ARCHIVED }
    public enum CalendarEventType { TERM, EXAM, HOLIDAY, EVENT, DEADLINE, OTHER }
    public enum CalendarEventStatus { DRAFT, PUBLISHED, CANCELLED }
}
