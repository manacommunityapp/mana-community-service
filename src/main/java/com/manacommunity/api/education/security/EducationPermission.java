package com.manacommunity.api.education.security;

/**
 * Fine-grained education permissions. Services ask "may this person do X" instead of "is this person a TEACHER", so a new role only
 * needs a row in the permission matrix, not another edit across the services.
 */
public enum EducationPermission {
    // Students and academics
    STUDENTS_VIEW("Students", "View student records"),
    STUDENTS_MANAGE("Students", "Create and edit student records"),
    ADMISSIONS_MANAGE("Students", "Run the admissions pipeline, tests and documents"),
    ATTENDANCE_MARK("Academics", "Mark class attendance"),
    ATTENDANCE_REQUEST_CORRECTION("Academics", "Request an attendance correction"),
    ATTENDANCE_APPROVE("Academics", "Approve or reject attendance corrections"),
    EXAMS_MANAGE("Academics", "Schedule examinations and publish results"),
    MARKS_ENTER("Academics", "Enter marks"),
    REPORTS_ACADEMIC("Academics", "Run attendance, marks and strength reports"),
    ACADEMIC_VIEW_ALL("Academics", "See every section, not only allocated ones"),
    DISCIPLINE_REPORT("Academics", "Report discipline incidents"),
    DISCIPLINE_MANAGE("Academics", "Review incidents, share with parents, issue suspensions"),
    PTM_HOST("Academics", "Publish parent-teacher meeting slots"),
    COMPLAINTS_MANAGE("Academics", "Assign and resolve complaints"),
    HOUSES_AWARD("Academics", "Award house points"),
    HOUSES_STAFF_VIEW("Academics", "List house members and the points ledger"),
    HOUSES_MANAGE("Academics", "Manage houses, categories and reversals"),

    // Finance and procurement
    FEES_VIEW("Finance", "View fee invoices and dues"),
    FEES_MANAGE("Finance", "Collect fees, refunds and concessions"),
    REPORTS_FINANCE("Finance", "Run fee dues and collection reports"),
    DASHBOARD_FINANCE("Finance", "See finance figures on the dashboard"),
    PROCUREMENT_REQUEST("Procurement", "Raise purchase requests"),
    PROCUREMENT_APPROVE("Procurement", "Approve or reject purchase requests"),
    PROCUREMENT_ORDER("Procurement", "Place orders and see every request"),
    PROCUREMENT_RECEIVE("Procurement", "Record goods received"),
    VENDORS_MANAGE("Procurement", "Manage vendors"),
    ASSETS_MANAGE("Procurement", "Manage the asset register and maintenance"),

    // Campus operations
    LIBRARY_MANAGE("Campus", "Run the library, fines and reservations"),
    HOSTEL_MANAGE("Campus", "Run hostel roll call and the mess menu"),
    TRANSPORT_MANAGE("Campus", "Manage vehicles, maintenance, fuel and routes"),
    HEALTH_WRITE("Campus", "Record nurse visits and check-ups"),
    HEALTH_READ_ALL("Campus", "Read every student's health records"),

    // Documents, people and access
    DOCUMENTS_TEMPLATES_READ("Administration", "List document templates"),
    DOCUMENTS_ISSUE("Administration", "Edit templates, generate, revoke and review documents"),
    DOCUMENTS_SIGN("Administration", "Sign documents as the institution"),
    HR_MANAGE("Administration", "Manage the HR link, staff provisioning and offboarding"),
    DASHBOARD_VIEW("Administration", "Open the management dashboard"),
    MEMBERS_MANAGE("Administration", "Add and remove institution members"),
    ROLES_MANAGE("Administration", "Edit roles, the permission matrix and campus scope");

    private final String group;
    private final String label;

    EducationPermission(String group, String label) {
        this.group = group;
        this.label = label;
    }

    public String group() {
        return group;
    }

    public String label() {
        return label;
    }

    /** Permissions that grant control over access itself; only administrator-level roles may hold them. */
    public boolean adminOnly() {
        return this == ROLES_MANAGE || this == MEMBERS_MANAGE || this == HR_MANAGE;
    }
}
