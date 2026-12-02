package com.manacommunity.api.education.service;

import com.manacommunity.api.events.dto.EventRequest;
import com.manacommunity.api.events.dto.EventResponse;
import com.manacommunity.api.events.service.EventService;
import com.manacommunity.api.sports.dto.SportsTournamentRequest;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.service.SportsTournamentService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/** Native inter-institution ecosystem bridged with Mana Sports and Mana Events. */
@Service @RequiredArgsConstructor
public class EducationEcosystemService {
    private final JdbcTemplate jdbc;
    @Autowired(required = false) private SportsTournamentService sportsTournamentService;
    @Autowired(required = false) private EventService eventService;
    @Autowired(required = false) private LoggedInUserService loggedInUserService;
    @Autowired(required = false) private com.manacommunity.api.media.repository.MediaRepository mediaRepository;
    @Transactional public Map<String,Object> createLeague(UserPrincipal a,Map<String,Object>b){Scope s=adminForAnyInstitution(a);String division=b.get("division")==null?"SCHOOL":b.get("division").toString().toUpperCase(Locale.ROOT);if(!Set.of("SCHOOL","COLLEGE","OPEN").contains(division))throw bad("division must be SCHOOL, COLLEGE, or OPEN");long id=insert("INSERT INTO manacommunity.education_sports_leagues(name,sport,division,description,age_group,season,starts_on,ends_on,venue,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,'OPEN',?) RETURNING id",req(b,"name"),req(b,"sport"),division,b.get("description"),b.get("ageGroup"),b.get("season"),b.get("startsOn"),b.get("endsOn"),b.get("venue"),s.u);return one("SELECT * FROM manacommunity.education_sports_leagues WHERE id=?",id);}
    @Transactional public Map<String,Object> inviteInstitution(UserPrincipal a,long league,long institution,Map<String,Object>b){Scope s=admin(a,institution);one("SELECT id FROM manacommunity.education_sports_leagues WHERE id=? AND status IN ('DRAFT','OPEN')",league);long id=insert("INSERT INTO manacommunity.education_sports_league_institutions(league_id,institution_id,community_id,team_name) VALUES (?,?,?,?) RETURNING id",league,institution,s.c,b.get("teamName"));return one("SELECT * FROM manacommunity.education_sports_league_institutions WHERE id=?",id);}
    @Transactional public Map<String,Object> respondLeague(UserPrincipal a,long participant,String status){Map<String,Object>p=one("SELECT * FROM manacommunity.education_sports_league_institutions WHERE id=?",participant);Scope s=admin(a,((Number)p.get("institution_id")).longValue());if(!Objects.equals(s.c,((Number)p.get("community_id")).longValue()))throw forbidden("Participant belongs to another community");status=status.toUpperCase(Locale.ROOT);if(!Set.of("ACCEPTED","WITHDRAWN").contains(status))throw bad("status must be ACCEPTED or WITHDRAWN");jdbc.update("UPDATE manacommunity.education_sports_league_institutions SET status=? WHERE id=?",status,participant);return one("SELECT * FROM manacommunity.education_sports_league_institutions WHERE id=?",participant);}
    @Transactional public Map<String,Object> createMatch(UserPrincipal a,long league,Map<String,Object>b){Scope s=adminForAnyInstitution(a);long home=num(b,"homeParticipantId"),away=num(b,"awayParticipantId");one("SELECT id FROM manacommunity.education_sports_league_institutions WHERE id=? AND league_id=? AND status='ACCEPTED'",home,league);one("SELECT id FROM manacommunity.education_sports_league_institutions WHERE id=? AND league_id=? AND status='ACCEPTED'",away,league);if(home==away)throw bad("A team cannot play itself");long id=insert("INSERT INTO manacommunity.education_sports_matches(league_id,home_participant_id,away_participant_id,starts_at,venue) VALUES (?,?,?,?,?) RETURNING id",league,home,away,b.get("startsAt"),b.get("venue"));return one("SELECT * FROM manacommunity.education_sports_matches WHERE id=?",id);}
    @Transactional public Map<String,Object> scoreMatch(UserPrincipal a,long match,Map<String,Object>b){Map<String,Object>m=one("SELECT x.*,h.institution_id AS home_institution,a.institution_id AS away_institution FROM manacommunity.education_sports_matches x JOIN manacommunity.education_sports_league_institutions h ON h.id=x.home_participant_id JOIN manacommunity.education_sports_league_institutions a ON a.id=x.away_participant_id WHERE x.id=? FOR UPDATE",match);Scope s=identity(a);long home=((Number)m.get("home_institution")).longValue(),away=((Number)m.get("away_institution")).longValue();if(!isAdminOf(s,home)&&!isAdminOf(s,away))throw forbidden("A participating institution administrator is required");int hs=(int)num(b,"homeScore"),as=(int)num(b,"awayScore");if(hs<0||as<0)throw bad("Scores cannot be negative");jdbc.update("UPDATE manacommunity.education_sports_matches SET home_score=?,away_score=?,status='COMPLETED' WHERE id=?",hs,as,match);return one("SELECT * FROM manacommunity.education_sports_matches WHERE id=?",match);}
    @Transactional(readOnly=true) public List<Map<String,Object>> leagues(UserPrincipal a,String division){identity(a);String base="SELECT l.*,p.id AS participant_id,p.status AS participation_status,p.team_name FROM manacommunity.education_sports_leagues l LEFT JOIN manacommunity.education_sports_league_institutions p ON p.league_id=l.id AND p.community_id=? WHERE l.status IN ('OPEN','SCHEDULED','COMPLETED')";if(division!=null&&!division.isBlank())return jdbc.queryForList(base+" AND l.division=? ORDER BY l.starts_on DESC NULLS LAST,l.id DESC",a.getCommunityId(),division.toUpperCase(Locale.ROOT));return jdbc.queryForList(base+" ORDER BY l.starts_on DESC NULLS LAST,l.id DESC",a.getCommunityId());}
    @Transactional(readOnly=true) public List<Map<String,Object>> participants(UserPrincipal a,long league){identity(a);return jdbc.queryForList("SELECT p.id,p.league_id,p.institution_id,p.team_name,p.status,manacommunity.education_verified_institution_name(p.institution_id) AS institution_name FROM manacommunity.education_sports_league_institutions p WHERE p.league_id=? AND (p.community_id=? OR p.status='ACCEPTED') ORDER BY p.id",league,a.getCommunityId());}
    @Transactional(readOnly=true) public List<Map<String,Object>> matches(UserPrincipal a,long league){Scope s=identity(a);Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_sports_league_institutions WHERE league_id=? AND community_id=? AND status='ACCEPTED'",Integer.class,league,s.c);if(n==null||n==0)throw forbidden("Institution must join this league");return jdbc.queryForList("SELECT x.*,h.team_name AS home_team,manacommunity.education_verified_institution_name(h.institution_id) AS home_institution,aw.team_name AS away_team,manacommunity.education_verified_institution_name(aw.institution_id) AS away_institution FROM manacommunity.education_sports_matches x JOIN manacommunity.education_sports_league_institutions h ON h.id=x.home_participant_id JOIN manacommunity.education_sports_league_institutions aw ON aw.id=x.away_participant_id WHERE x.league_id=? ORDER BY x.starts_at",league);}
    @Transactional(readOnly=true) public List<Map<String,Object>> standings(UserPrincipal a,long league){identity(a);return jdbc.queryForList("""
        SELECT p.id AS participant_id,p.team_name,manacommunity.education_verified_institution_name(p.institution_id) AS institution_name,
          COUNT(m.id) AS played,
          COUNT(m.id) FILTER(WHERE (m.home_participant_id=p.id AND m.home_score>m.away_score) OR (m.away_participant_id=p.id AND m.away_score>m.home_score)) AS won,
          COUNT(m.id) FILTER(WHERE m.home_score=m.away_score) AS drawn,
          COUNT(m.id) FILTER(WHERE (m.home_participant_id=p.id AND m.home_score<m.away_score) OR (m.away_participant_id=p.id AND m.away_score<m.home_score)) AS lost,
          COALESCE(SUM(CASE WHEN (m.home_participant_id=p.id AND m.home_score>m.away_score) OR (m.away_participant_id=p.id AND m.away_score>m.home_score) THEN 3 WHEN m.home_score=m.away_score THEN 1 ELSE 0 END),0) AS points
        FROM manacommunity.education_sports_league_institutions p
        LEFT JOIN manacommunity.education_sports_matches m ON m.league_id=p.league_id AND m.status='COMPLETED' AND (m.home_participant_id=p.id OR m.away_participant_id=p.id)
        WHERE p.league_id=? AND p.status='ACCEPTED'
        GROUP BY p.id,p.team_name,p.institution_id
        ORDER BY points DESC,won DESC,p.id
        """,league);}

    @Transactional public Map<String,Object> createNetworkPost(UserPrincipal a,long institution,Map<String,Object>b){Scope s=member(a,institution);String postType=b.get("postType")==null?"ANNOUNCEMENT":b.get("postType").toString().toUpperCase(Locale.ROOT);if(!Set.of("ANNOUNCEMENT","EVENT","BEST_PRACTICE","COMPETITION","SEMINAR").contains(postType))throw bad("Invalid network postType");String visibility=b.get("visibility")==null?"NETWORK":b.get("visibility").toString().toUpperCase(Locale.ROOT);if(!Set.of("INSTITUTION","NETWORK").contains(visibility))throw bad("Invalid visibility");Object ev=b.get("eventDate")==null||b.get("eventDate").toString().isBlank()?null:java.sql.Date.valueOf(b.get("eventDate").toString());long id=insert("INSERT INTO manacommunity.education_network_posts(institution_id,community_id,author_user_id,post_type,title,body,visibility,event_date) VALUES (?,?,?,?,?,?,?,?) RETURNING id",institution,s.c,s.u,postType,req(b,"title"),req(b,"body"),visibility,ev);return one("SELECT * FROM manacommunity.education_network_posts WHERE id=?",id);}
    @Transactional(readOnly=true) public List<Map<String,Object>> networkPosts(UserPrincipal a,String postType){Scope s=identity(a);String base="SELECT p.*,manacommunity.education_verified_institution_name(p.institution_id) AS institution_name,(SELECT COUNT(*) FROM manacommunity.education_network_post_comments c WHERE c.post_id=p.id) AS comment_count FROM manacommunity.education_network_posts p WHERE p.status='ACTIVE' AND (p.community_id=? OR (p.visibility='NETWORK' AND manacommunity.education_verified_institution_status(p.institution_id)='VERIFIED'))";if(postType!=null&&!postType.isBlank())return jdbc.queryForList(base+" AND p.post_type=? ORDER BY p.created_at DESC LIMIT 200",s.c,postType.toUpperCase(Locale.ROOT));return jdbc.queryForList(base+" ORDER BY p.created_at DESC LIMIT 200",s.c);}
    @Transactional public Map<String,Object> addNetworkComment(UserPrincipal a,long postId,Map<String,Object>b){Scope s=identity(a);one("SELECT id FROM manacommunity.education_network_posts WHERE id=? AND status='ACTIVE' AND (community_id=? OR (visibility='NETWORK' AND manacommunity.education_verified_institution_status(institution_id)='VERIFIED'))",postId,s.c);long id=insert("INSERT INTO manacommunity.education_network_post_comments(post_id,author_user_id,author_community_id,body) VALUES (?,?,?,?) RETURNING id",postId,s.u,s.c,req(b,"body"));return one("SELECT c.*,u.email AS author_email FROM manacommunity.education_network_post_comments c JOIN manacommunity.app_user u ON u.id=c.author_user_id WHERE c.id=?",id);}
    @Transactional(readOnly=true) public List<Map<String,Object>> networkComments(UserPrincipal a,long postId){Scope s=identity(a);one("SELECT id FROM manacommunity.education_network_posts WHERE id=? AND status='ACTIVE' AND (community_id=? OR (visibility='NETWORK' AND manacommunity.education_verified_institution_status(institution_id)='VERIFIED'))",postId,s.c);return jdbc.queryForList("SELECT c.*,u.email AS author_email FROM manacommunity.education_network_post_comments c JOIN manacommunity.app_user u ON u.id=c.author_user_id WHERE c.post_id=? ORDER BY c.created_at DESC LIMIT 100",postId);}

    @Transactional public Map<String,Object> createListing(UserPrincipal a,long institution,Map<String,Object>b){Scope s=member(a,institution);String category=req(b,"category").toUpperCase(Locale.ROOT);if(!Set.of("BOOK","UNIFORM","EQUIPMENT","SERVICE","OTHER").contains(category))throw bad("Unsupported marketplace category");BigDecimal price=money(b,"price");if(price.signum()<0)throw bad("price cannot be negative");long id=insert("INSERT INTO manacommunity.education_marketplace_listings(institution_id,community_id,seller_user_id,category,title,description,price,currency,condition) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",institution,s.c,s.u,category,req(b,"title"),b.get("description"),price,b.getOrDefault("currency","INR"),b.get("condition"));return one("SELECT * FROM manacommunity.education_marketplace_listings WHERE id=?",id);}
    @Transactional(readOnly=true) public List<Map<String,Object>> listings(UserPrincipal a,String category){identity(a);if(category==null||category.isBlank())return jdbc.queryForList("SELECT l.*,manacommunity.education_verified_institution_name(l.institution_id) AS institution_name FROM manacommunity.education_marketplace_listings l WHERE l.status='ACTIVE' AND manacommunity.education_verified_institution_name(l.institution_id) IS NOT NULL ORDER BY l.created_at DESC LIMIT 200");return jdbc.queryForList("SELECT l.*,manacommunity.education_verified_institution_name(l.institution_id) AS institution_name FROM manacommunity.education_marketplace_listings l WHERE l.status='ACTIVE' AND manacommunity.education_verified_institution_name(l.institution_id) IS NOT NULL AND l.category=? ORDER BY l.created_at DESC LIMIT 200",category.toUpperCase(Locale.ROOT));}
    @Transactional public Map<String,Object> orderListing(UserPrincipal a,long listing,int quantity){Scope s=identity(a);if(quantity<1||quantity>100)throw bad("quantity must be between 1 and 100");Map<String,Object>l=one("SELECT l.*,manacommunity.education_verified_institution_status(l.institution_id) AS institution_status FROM manacommunity.education_marketplace_listings l WHERE l.id=? AND l.status='ACTIVE' FOR UPDATE",listing);if(!"VERIFIED".equals(l.get("institution_status")))throw bad("Seller institution is not verified");BigDecimal unit=(BigDecimal)l.get("price"),total=unit.multiply(BigDecimal.valueOf(quantity)).setScale(2,RoundingMode.HALF_UP);long id=insert("INSERT INTO manacommunity.education_marketplace_orders(listing_id,buyer_user_id,quantity,unit_price,total) VALUES (?,?,?,?,?) RETURNING id",listing,s.u,quantity,unit,total);return one("SELECT o.*,l.title,l.category,l.institution_id,l.community_id FROM manacommunity.education_marketplace_orders o JOIN manacommunity.education_marketplace_listings l ON l.id=o.listing_id WHERE o.id=?",id);}
    @Transactional public Map<String,Object> updateOrder(UserPrincipal a,long order,String status,String paymentReference){Scope s=identity(a);Map<String,Object>o=one("SELECT o.*,l.seller_user_id FROM manacommunity.education_marketplace_orders o JOIN manacommunity.education_marketplace_listings l ON l.id=o.listing_id WHERE o.id=? FOR UPDATE",order);status=status.toUpperCase(Locale.ROOT);if(Objects.equals(o.get("buyer_user_id"),s.u)){if(!"CANCELLED".equals(status)||!"PLACED".equals(o.get("status")))throw forbidden("Buyer may only cancel a newly placed order");}else if(!Objects.equals(o.get("seller_user_id"),s.u)){throw forbidden("Only the seller or buyer can update this order");}else if(!Set.of("ACCEPTED","READY","COMPLETED","CANCELLED").contains(status))throw bad("Invalid seller order status");if("COMPLETED".equals(status)&& (paymentReference==null||paymentReference.isBlank()))throw bad("Record payment reference before completing an order");jdbc.update("UPDATE manacommunity.education_marketplace_orders SET status=?,payment_reference=COALESCE(?,payment_reference) WHERE id=?",status,paymentReference,order);if("COMPLETED".equals(status))jdbc.update("UPDATE manacommunity.education_marketplace_listings SET status='SOLD',updated_at=NOW() WHERE id=?",o.get("listing_id"));return one("SELECT * FROM manacommunity.education_marketplace_orders WHERE id=?",order);}

    @Transactional public Map<String,Object> createTutor(UserPrincipal a,long institution,Map<String,Object>b){Scope s=member(a,institution);String mode=b.get("mode")==null?"HYBRID":b.get("mode").toString().toUpperCase(Locale.ROOT);if(!Set.of("ONLINE","IN_PERSON","HYBRID").contains(mode))throw bad("mode must be ONLINE, IN_PERSON, or HYBRID");BigDecimal rate=b.get("hourlyRate")==null?BigDecimal.ZERO:money(b,"hourlyRate");long id=insert("INSERT INTO manacommunity.education_tutor_profiles(institution_id,community_id,user_id,display_name,subjects,mode,hourly_rate,city,bio) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT (institution_id,user_id) DO UPDATE SET display_name=EXCLUDED.display_name,subjects=EXCLUDED.subjects,mode=EXCLUDED.mode,hourly_rate=EXCLUDED.hourly_rate,city=EXCLUDED.city,bio=EXCLUDED.bio,active=TRUE RETURNING id",institution,s.c,s.u,req(b,"displayName"),req(b,"subjects"),mode,rate,b.get("city"),b.get("bio"));return one("SELECT * FROM manacommunity.education_tutor_profiles WHERE id=?",id);}
    @Transactional(readOnly=true) public List<Map<String,Object>> tutors(UserPrincipal a,String subject){Scope s=identity(a);String sql="SELECT t.*,manacommunity.education_verified_institution_name(t.institution_id) AS institution_name FROM manacommunity.education_tutor_profiles t WHERE t.active=TRUE AND (t.community_id=? OR manacommunity.education_verified_institution_status(t.institution_id)='VERIFIED')";if(subject!=null&&!subject.isBlank())return jdbc.queryForList(sql+" AND LOWER(t.subjects) LIKE ? ORDER BY t.created_at DESC LIMIT 100",s.c,"%"+subject.trim().toLowerCase(Locale.ROOT)+"%");return jdbc.queryForList(sql+" ORDER BY t.created_at DESC LIMIT 100",s.c);}
    @Transactional public Map<String,Object> reviewListing(UserPrincipal a,long listing,Map<String,Object>b){Scope s=identity(a);one("SELECT id FROM manacommunity.education_marketplace_listings WHERE id=? AND status IN ('ACTIVE','SOLD')",listing);int rating=(int)num(b,"rating");if(rating<1||rating>5)throw bad("rating must be between 1 and 5");long id=insert("INSERT INTO manacommunity.education_marketplace_reviews(listing_id,reviewer_user_id,reviewer_community_id,rating,review_text) VALUES (?,?,?,?,?) ON CONFLICT (listing_id,reviewer_user_id) DO UPDATE SET rating=EXCLUDED.rating,review_text=EXCLUDED.review_text RETURNING id",listing,s.u,s.c,rating,b.get("reviewText"));return one("SELECT * FROM manacommunity.education_marketplace_reviews WHERE id=?",id);}
    @Transactional(readOnly=true) public List<Map<String,Object>> listingReviews(UserPrincipal a,long listing){identity(a);return jdbc.queryForList("SELECT r.*,u.email AS reviewer_email FROM manacommunity.education_marketplace_reviews r JOIN manacommunity.app_user u ON u.id=r.reviewer_user_id WHERE r.listing_id=? ORDER BY r.created_at DESC LIMIT 100",listing);}

    // ── Bridge to Existing Mana Sports (sports_tournament / sports_event) ──
    @Transactional
    public Map<String,Object> linkOrCreateSportsTournament(UserPrincipal a,long institution,Map<String,Object> b) {
        Scope s=admin(a,institution);
        String division=b.get("division")==null?"INTER_SCHOOL":b.get("division").toString().toUpperCase(Locale.ROOT);
        if(!Set.of("SCHOOL","COLLEGE","INTER_SCHOOL","INTER_COLLEGE","OPEN").contains(division))throw bad("division must be SCHOOL, COLLEGE, INTER_SCHOOL, INTER_COLLEGE, or OPEN");
        String visibility=b.get("visibility")==null?"NETWORK":b.get("visibility").toString().toUpperCase(Locale.ROOT);
        if(!Set.of("INSTITUTION","NETWORK").contains(visibility))throw bad("visibility must be INSTITUTION or NETWORK");
        Long tournamentId;
        if(b.get("sportsTournamentId")!=null) {
            tournamentId=num(b,"sportsTournamentId");
            one("SELECT id FROM manacommunity.sports_tournament WHERE id=? AND community_id=?",tournamentId,s.c);
        } else {
            if(sportsTournamentService==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Mana Sports tournament service unavailable");
            SportsTournamentRequest req=new SportsTournamentRequest();
            req.setName(req(b,"name"));
            req.setCommunityId(s.c);
            req.setDescription(b.get("description")==null?null:b.get("description").toString());
            req.setTournamentLevel(division);
            if(b.get("eventDateStart")!=null&&!b.get("eventDateStart").toString().isBlank()) req.setEventDateStart(LocalDate.parse(b.get("eventDateStart").toString()));
            if(b.get("eventDateEnd")!=null&&!b.get("eventDateEnd").toString().isBlank()) req.setEventDateEnd(LocalDate.parse(b.get("eventDateEnd").toString()));
            if(b.get("registrationDateStart")!=null&&!b.get("registrationDateStart").toString().isBlank()) req.setRegistrationDateStart(LocalDate.parse(b.get("registrationDateStart").toString()));
            if(b.get("registrationDateEnd")!=null&&!b.get("registrationDateEnd").toString().isBlank()) req.setRegistrationDateEnd(LocalDate.parse(b.get("registrationDateEnd").toString()));
            if(b.get("maxParticipants") instanceof Number n && n.intValue()>=2) req.setMaxParticipants(n.intValue());
            if(b.get("contactName")!=null) req.setContactName(b.get("contactName").toString());
            if(b.get("contactEmail")!=null) req.setContactEmail(b.get("contactEmail").toString());
            if(b.get("contactNumber")!=null) req.setContactNumber(b.get("contactNumber").toString());
            SportsTournament created=sportsTournamentService.saveTournamentRecord(req,Boolean.TRUE);
            tournamentId=created.getId();
        }
        Long sportsEventId=b.get("sportsEventId")==null?null:num(b,"sportsEventId");
        Long yearId=b.get("academicYearId")==null?null:num(b,"academicYearId");
        long linkId=insert("""
                INSERT INTO manacommunity.education_sports_tournament_links(institution_id,community_id,sports_tournament_id,sports_event_id,division,academic_year_id,visibility,notes,linked_by)
                VALUES (?,?,?,?,?,?,?,?,?)
                ON CONFLICT (institution_id,sports_tournament_id) DO UPDATE SET division=EXCLUDED.division,visibility=EXCLUDED.visibility,sports_event_id=COALESCE(EXCLUDED.sports_event_id,manacommunity.education_sports_tournament_links.sports_event_id),notes=COALESCE(EXCLUDED.notes,manacommunity.education_sports_tournament_links.notes)
                RETURNING id
                """,institution,s.c,tournamentId,sportsEventId,division,yearId,visibility,b.get("notes"),s.u);
        Map<String,Object> out=new LinkedHashMap<>(one("SELECT * FROM manacommunity.education_sports_tournament_links WHERE id=?",linkId));
        out.put("webPath","/sports");
        out.put("mobilePath","/sports/tournament/"+tournamentId);
        return out;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> bridgedSportsTournaments(UserPrincipal a,long institution,String division) {
        Scope s=identity(a);
        String sql="""
                SELECT l.id,l.institution_id,l.sports_tournament_id,l.sports_event_id,l.division,l.visibility,l.notes,l.created_at,
                       manacommunity.education_verified_institution_name(l.institution_id) AS institution_name,
                       t.name AS tournament_name,t.description,t.event_date_start,t.event_date_end,t.registration_date_start,t.registration_date_end,
                       t.max_participants,t.registration_status,
                       (SELECT COUNT(*) FROM manacommunity.sports_event se WHERE se.tournament_id=t.id) AS sports_events_count,
                       '/sports' AS web_path,
                       '/sports/tournament/'||t.id AS mobile_path
                FROM manacommunity.education_sports_tournament_links l
                JOIN manacommunity.sports_tournament t ON t.id=l.sports_tournament_id
                WHERE (l.institution_id=? AND l.community_id=?)
                   OR (l.visibility='NETWORK' AND manacommunity.education_verified_institution_status(l.institution_id)='VERIFIED')
                """;
        if(division!=null&&!division.isBlank()) return jdbc.queryForList(sql+" AND l.division=? ORDER BY t.event_date_start DESC NULLS LAST,l.id DESC",institution,s.c,division.toUpperCase(Locale.ROOT));
        return jdbc.queryForList(sql+" ORDER BY t.event_date_start DESC NULLS LAST,l.id DESC",institution,s.c);
    }

    @Transactional
    public Map<String,Object> unlinkSportsTournament(UserPrincipal a,long institution,long linkId) {
        Scope s=admin(a,institution);
        int n=jdbc.update("DELETE FROM manacommunity.education_sports_tournament_links WHERE id=? AND institution_id=? AND community_id=?",linkId,institution,s.c);
        if(n==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Sports tournament bridge link not found");
        return Map.of("unlinked",true,"id",linkId);
    }

    // ── Bridge to Existing Mana Events (event_community, ticketing, cultural, sponsors, budgets, gallery) ──
    @Transactional
    public Map<String,Object> linkOrCreateCommunityEvent(UserPrincipal a,long institution,Map<String,Object> b) {
        Scope s=admin(a,institution);
        String cat=b.get("eventCategory")==null?"ANNUAL_DAY":b.get("eventCategory").toString().toUpperCase(Locale.ROOT);
        if(!Set.of("ANNUAL_DAY","CULTURAL_FEST","SPORTS_DAY","CONVOCATION","SCIENCE_EXPO","ALUMNI_MEET","PTM","OTHER").contains(cat))throw bad("Invalid eventCategory");
        String visibility=b.get("visibility")==null?"INSTITUTION":b.get("visibility").toString().toUpperCase(Locale.ROOT);
        if(!Set.of("INSTITUTION","NETWORK").contains(visibility))throw bad("visibility must be INSTITUTION or NETWORK");
        Long eventId;
        if(b.get("eventId")!=null) {
            eventId=num(b,"eventId");
            one("SELECT id FROM manacommunity.event_community WHERE id=? AND community_id=?",eventId,s.c);
        } else {
            if(eventService==null||loggedInUserService==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Mana Events service unavailable");
            AppUser user=loggedInUserService.resolve(a);
            EventRequest req=new EventRequest();
            req.setTitle(req(b,"title"));
            req.setDescription(b.get("description")==null?null:b.get("description").toString());
            String mappedType=switch(cat){
                case "ANNUAL_DAY","CULTURAL_FEST" -> "CULTURAL";
                case "SPORTS_DAY" -> "SPORTS";
                case "CONVOCATION","SCIENCE_EXPO" -> "CONFERENCE";
                case "PTM" -> "MEETING";
                default -> "GENERAL";
            };
            req.setType(b.get("type")==null?mappedType:b.get("type").toString().toUpperCase(Locale.ROOT));
            req.setStartDate(b.get("startDate")==null?LocalDate.now().plusDays(7).toString():b.get("startDate").toString());
            if(b.get("endDate")!=null&&!b.get("endDate").toString().isBlank()) req.setEndDate(b.get("endDate").toString());
            if(b.get("venue")!=null) req.setVenue(b.get("venue").toString());
            if(b.get("location")!=null) req.setLocation(b.get("location").toString());
            req.setPriceType(b.get("priceType")==null?"FREE":b.get("priceType").toString().toUpperCase(Locale.ROOT));
            if(b.get("price") instanceof Number n) req.setPrice(n.doubleValue());
            if(b.get("capacity") instanceof Number n && n.intValue()>=1) req.setCapacity(n.intValue());
            req.setCategory(cat);
            req.setStatus("PUBLISHED");
            EventResponse created=eventService.create(req,user,user.getCommunity());
            eventId=created.getId();
        }
        Long yearId=b.get("academicYearId")==null?null:num(b,"academicYearId");
        long linkId=insert("""
                INSERT INTO manacommunity.education_community_event_links(institution_id,community_id,event_id,event_category,academic_year_id,visibility,notes,linked_by)
                VALUES (?,?,?,?,?,?,?,?)
                ON CONFLICT (institution_id,event_id) DO UPDATE SET event_category=EXCLUDED.event_category,visibility=EXCLUDED.visibility,notes=COALESCE(EXCLUDED.notes,manacommunity.education_community_event_links.notes)
                RETURNING id
                """,institution,s.c,eventId,cat,yearId,visibility,b.get("notes"),s.u);
        Map<String,Object> out=new LinkedHashMap<>(one("SELECT * FROM manacommunity.education_community_event_links WHERE id=?",linkId));
        out.put("webPath","/events");
        out.put("publicRegisterPath","/event-register/"+eventId);
        out.put("mobilePath","/tabs/events");
        return out;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> bridgedCommunityEvents(UserPrincipal a,long institution,String category) {
        Scope s=identity(a);
        String sql="""
                SELECT l.id,l.institution_id,l.event_id,l.event_category,l.visibility,l.notes,l.created_at,
                       manacommunity.education_verified_institution_name(l.institution_id) AS institution_name,
                       e.title,e.description,e.type AS event_type,e.start_date,e.end_date,e.venue,e.location,e.price_type,e.price,e.capacity,e.status,
                       (SELECT COUNT(*) FROM manacommunity.event_ticket_categories tc WHERE tc.event_id=e.id) AS ticket_categories_count,
                       (SELECT COUNT(*) FROM manacommunity.event_booking_registrations br WHERE br.main_event_id=e.id) AS registrations_count,
                       (SELECT COUNT(*) FROM manacommunity.event_sponsor sp WHERE sp.event_id=e.id) AS sponsors_count,
                       (SELECT COUNT(*) FROM manacommunity.event_gallery_item gi WHERE gi.event_id=e.id) AS gallery_count,
                       '/events' AS web_path,
                       '/event-register/'||e.id AS public_register_path,
                       '/tabs/events' AS mobile_path
                FROM manacommunity.education_community_event_links l
                JOIN manacommunity.event_community e ON e.id=l.event_id
                WHERE (l.institution_id=? AND l.community_id=?)
                   OR (l.visibility='NETWORK' AND manacommunity.education_verified_institution_status(l.institution_id)='VERIFIED')
                """;
        if(category!=null&&!category.isBlank()) return jdbc.queryForList(sql+" AND l.event_category=? ORDER BY e.start_date DESC,l.id DESC",institution,s.c,category.toUpperCase(Locale.ROOT));
        return jdbc.queryForList(sql+" ORDER BY e.start_date DESC,l.id DESC",institution,s.c);
    }

    @Transactional
    public Map<String,Object> unlinkCommunityEvent(UserPrincipal a,long institution,long linkId) {
        Scope s=admin(a,institution);
        int n=jdbc.update("DELETE FROM manacommunity.education_community_event_links WHERE id=? AND institution_id=? AND community_id=?",linkId,institution,s.c);
        if(n==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Community event bridge link not found");
        return Map.of("unlinked",true,"id",linkId);
    }

    /** Horizontal Mana Ticketing bridge: adds ticket tier directly into manacommunity.event_ticket_categories (no parallel table). */
    @Transactional
    public Map<String,Object> addEventTicketCategory(UserPrincipal a,long institution,long eventId,Map<String,Object> b) {
        Scope s=admin(a,institution);
        one("SELECT id FROM manacommunity.education_community_event_links WHERE institution_id=? AND community_id=? AND event_id=?",institution,s.c,eventId);
        String name=req(b,"name");
        double price=b.get("price")==null?0.0:((Number)b.get("price")).doubleValue();
        if(price<0)throw bad("price must be non-negative");
        Integer capacity=b.get("capacity") instanceof Number n?n.intValue():null;
        Integer seats=b.get("seats") instanceof Number n?n.intValue():1;
        String code=b.get("ticketCode")==null?"EDU-TKT-"+eventId+"-"+UUID.randomUUID().toString().substring(0,5).toUpperCase(Locale.ROOT):b.get("ticketCode").toString().trim();
        long id=insert("""
                INSERT INTO manacommunity.event_ticket_categories
                    (event_id,community_id,ticket_code,name,price,capacity,seats,description,display_order,is_active,created_at,updated_at,created_by,updated_by)
                VALUES (?,?,?,?,?,?,?,?,?,TRUE,NOW(),NOW(),?,?) RETURNING id
                """,eventId,s.c,code,name,price,capacity,seats,b.get("description"),b.get("displayOrder") instanceof Number n?n.intValue():1,s.u,s.u);
        Map<String,Object> out=new LinkedHashMap<>(one("SELECT * FROM manacommunity.event_ticket_categories WHERE id=?",id));
        out.put("publicRegisterPath","/event-register/"+eventId);
        return out;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> eventTicketCategories(UserPrincipal a,long institution,long eventId) {
        Scope s=member(a,institution);
        one("SELECT id FROM manacommunity.education_community_event_links WHERE institution_id=? AND community_id=? AND event_id=?",institution,s.c,eventId);
        return jdbc.queryForList("SELECT * FROM manacommunity.event_ticket_categories WHERE event_id=? AND is_active=TRUE ORDER BY display_order,id",eventId);
    }

    /** Horizontal Mana Event Gallery bridge: adds photos directly into manacommunity.event_gallery_item (no parallel table). */
    @Transactional
    public Map<String,Object> addEventGalleryItem(UserPrincipal a,long institution,long eventId,Map<String,Object> b) {
        Scope s=admin(a,institution);
        one("SELECT id FROM manacommunity.education_community_event_links WHERE institution_id=? AND community_id=? AND event_id=?",institution,s.c,eventId);
        String url=b.get("url")==null?null:b.get("url").toString().trim();
        String mediaExtId=b.get("mediaId")==null?null:b.get("mediaId").toString().trim();
        if((url==null||url.isBlank()) && mediaExtId!=null && !mediaExtId.isBlank()) {
            if(mediaRepository!=null) {
                try {
                    UUID uuid=UUID.fromString(mediaExtId);
                    url=mediaRepository.findByExternalIdAndCommunityIdAndDeletedFalse(uuid,s.c)
                            .map(m->"/api/media/"+m.getExternalId())
                            .orElse("/api/media/"+uuid);
                } catch(Exception ignored) {
                    url="/api/media/"+mediaExtId;
                }
            } else {
                url="/api/media/"+mediaExtId;
            }
        }
        if(url==null||url.isBlank())throw bad("Provide an S3 mediaId or image url");
        long id=insert("""
                INSERT INTO manacommunity.event_gallery_item
                    (event_id,url,media_external_id,thumbnail_url,media_type,album_name,category,caption,featured,sort_order,community_id,uploaded_by,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,NOW()) RETURNING id
                """,eventId,url,mediaExtId,b.get("thumbnailUrl")==null?url:b.get("thumbnailUrl"),
                b.get("mediaType")==null?"IMAGE":b.get("mediaType").toString().toUpperCase(Locale.ROOT),
                b.get("albumName")==null?"Campus Highlights":b.get("albumName"),
                b.get("category")==null?"EDUCATION":b.get("category"),
                b.get("caption"),Boolean.TRUE.equals(b.get("featured")),
                b.get("sortOrder") instanceof Number n?n.intValue():0,s.c,s.u);
        return one("SELECT * FROM manacommunity.event_gallery_item WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> eventGallery(UserPrincipal a,long institution,long eventId) {
        Scope s=member(a,institution);
        one("SELECT id FROM manacommunity.education_community_event_links WHERE institution_id=? AND community_id=? AND event_id=?",institution,s.c,eventId);
        return jdbc.queryForList("SELECT * FROM manacommunity.event_gallery_item WHERE event_id=? ORDER BY COALESCE(featured,FALSE) DESC,sort_order,created_at DESC",eventId);
    }

    /** Horizontal bridge linking an Education Marketplace listing to Mana Commerce catalog product ID (V632). */
    @Transactional
    public Map<String,Object> linkListingToCommerce(UserPrincipal a,long institution,long listingId,Map<String,Object> b) {
        Scope s=admin(a,institution);
        one("SELECT id FROM manacommunity.education_marketplace_listings WHERE id=? AND institution_id=? AND community_id=?",listingId,institution,s.c);
        long productId=num(b,"commerceProductId");
        if(productId<=0)throw bad("commerceProductId must be positive");
        jdbc.update("UPDATE manacommunity.education_marketplace_listings SET commerce_product_id=?,updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",productId,listingId,institution,s.c);
        return one("SELECT * FROM manacommunity.education_marketplace_listings WHERE id=?",listingId);
    }

    /** Cross-community abuse / moderation report filing (V632). */
    @Transactional
    public Map<String,Object> createModerationReport(UserPrincipal a,Map<String,Object> b) {
        Scope s=identity(a);
        String type=req(b,"targetType").toUpperCase(Locale.ROOT);
        if(!Set.of("NETWORK_POST","MARKETPLACE_LISTING","ALUMNI_PROFILE","TUTOR_PROFILE").contains(type)) {
            throw bad("targetType must be NETWORK_POST, MARKETPLACE_LISTING, ALUMNI_PROFILE, or TUTOR_PROFILE");
        }
        long targetId=num(b,"targetId");
        String reason=req(b,"reason");
        String targetSql=switch(type) {
            case "NETWORK_POST" -> "SELECT institution_id,community_id FROM manacommunity.education_network_posts WHERE id=?";
            case "MARKETPLACE_LISTING" -> "SELECT institution_id,community_id FROM manacommunity.education_marketplace_listings WHERE id=?";
            case "ALUMNI_PROFILE" -> "SELECT institution_id,community_id FROM manacommunity.education_alumni_profiles WHERE id=?";
            default -> "SELECT institution_id,community_id FROM manacommunity.education_tutor_profiles WHERE id=?";
        };
        Map<String,Object> target=one(targetSql,targetId);
        long targetInst=((Number)target.get("institution_id")).longValue();
        long targetCid=((Number)target.get("community_id")).longValue();
        long id=insert("""
                INSERT INTO manacommunity.education_moderation_reports
                    (institution_id,community_id,reporter_user_id,reporter_community_id,target_type,target_id,reason)
                VALUES (?,?,?,?,?,?,?) RETURNING id
                """,targetInst,targetCid,s.u,s.c,type,targetId,reason);
        return one("SELECT * FROM manacommunity.education_moderation_reports WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> moderationReports(UserPrincipal a,long institution,String status) {
        Scope s=admin(a,institution);
        if(status!=null&&!status.isBlank()) {
            return jdbc.queryForList("SELECT * FROM manacommunity.education_moderation_reports WHERE institution_id=? AND community_id=? AND status=? ORDER BY created_at DESC LIMIT 100",institution,s.c,status.toUpperCase(Locale.ROOT));
        }
        return jdbc.queryForList("SELECT * FROM manacommunity.education_moderation_reports WHERE institution_id=? AND community_id=? ORDER BY created_at DESC LIMIT 100",institution,s.c);
    }

    @Transactional
    public Map<String,Object> reviewModerationReport(UserPrincipal a,long institution,long reportId,Map<String,Object> b) {
        Scope s=admin(a,institution);
        Map<String,Object> r=one("SELECT * FROM manacommunity.education_moderation_reports WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",reportId,institution,s.c);
        String nextStatus=req(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("UNDER_REVIEW","RESOLVED","DISMISSED").contains(nextStatus))throw bad("status must be UNDER_REVIEW, RESOLVED, or DISMISSED");
        jdbc.update("UPDATE manacommunity.education_moderation_reports SET status=?,resolution_note=?,reviewed_by=?,reviewed_at=NOW() WHERE id=?",
                nextStatus,b.get("resolutionNote"),s.u,reportId);
        if("RESOLVED".equals(nextStatus)&&Boolean.TRUE.equals(b.get("hideTarget"))) {
            long targetId=((Number)r.get("target_id")).longValue();
            switch(String.valueOf(r.get("target_type"))) {
                case "NETWORK_POST" -> jdbc.update("UPDATE manacommunity.education_network_posts SET visibility='INSTITUTION' WHERE id=? AND institution_id=? AND community_id=?",targetId,institution,s.c);
                case "MARKETPLACE_LISTING" -> jdbc.update("UPDATE manacommunity.education_marketplace_listings SET status='CANCELLED',updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",targetId,institution,s.c);
                case "TUTOR_PROFILE" -> jdbc.update("UPDATE manacommunity.education_tutor_profiles SET active=FALSE WHERE id=? AND institution_id=? AND community_id=?",targetId,institution,s.c);
                default -> jdbc.update("UPDATE manacommunity.education_alumni_profiles SET visibility='PRIVATE',updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",targetId,institution,s.c);
            }
        }
        return one("SELECT * FROM manacommunity.education_moderation_reports WHERE id=?",reportId);
    }

    private Scope member(UserPrincipal a,long i){Scope s=identity(a);Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members m JOIN manacommunity.education_institutions x ON x.id=m.institution_id AND x.community_id=m.community_id WHERE m.institution_id=? AND m.community_id=? AND m.user_id=? AND m.status='ACTIVE' AND x.status='VERIFIED'",Integer.class,i,s.c,s.u);if(n==null||n==0)throw forbidden("Verified institution membership required");return s;}
    private Scope admin(UserPrincipal a,long i){Scope s=member(a,i);String role=one("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",i,s.c,s.u).get("role").toString();if(!Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))throw forbidden("Institution administrator required");return s;}
    private Scope adminForAnyInstitution(UserPrincipal a){Scope s=identity(a);Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE community_id=? AND user_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL')",Integer.class,s.c,s.u);if(n==null||n==0)throw forbidden("Verified institution administrator required");return s;}
    private boolean isAdminOf(Scope s,long i){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL')",Integer.class,i,s.c,s.u);return n!=null&&n>0;}
    private Scope identity(UserPrincipal a){if(a==null||a.getId()==null||a.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");return new Scope(a.getCommunityId(),a.getId());}
    private Map<String,Object>one(String q,Object...p){try{return jdbc.queryForMap(q,p);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Education ecosystem record not found");}}
    private long insert(String q,Object...p){return jdbc.queryForObject(q,Long.class,p);}private long num(Map<String,Object>b,String k){Object v=b.get(k);if(v instanceof Number n)return n.longValue();throw bad(k+" is required");}private String req(Map<String,Object>b,String k){Object v=b.get(k);if(v==null||v.toString().isBlank())throw bad(k+" is required");return v.toString().trim();}private BigDecimal money(Map<String,Object>b,String k){try{return new BigDecimal(req(b,k)).setScale(2,RoundingMode.HALF_UP);}catch(Exception e){throw bad(k+" must be numeric");}}private ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}private ResponseStatusException forbidden(String m){return new ResponseStatusException(HttpStatus.FORBIDDEN,m);}private record Scope(long c,long u){}
}
