package com.krs.backend.services;

import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDeposit;
import com.krs.backend.models.ProjectLocation;
import com.krs.backend.models.RaBill;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OOM-safe multi-word cross-column search using parameterized JPA CriteriaBuilder.
 * Never executes raw SQL and bounds candidate fetches to MAX_CANDIDATES rows.
 */
@Service
public class AiSmartSearchService {

    private static final int MAX_CANDIDATES = 25;

    private static final Map<String, String> TYPO_MAP = buildTypoMap();

    @PersistenceContext
    private EntityManager entityManager;

    private static Map<String, String> buildTypoMap() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("colosed", "closed");
        m.put("clsoed", "closed");
        m.put("clozed", "closed");
        m.put("descnding", "descending");
        m.put("decending", "descending");
        m.put("desending", "descending");
        m.put("ascnding", "ascending");
        m.put("acending", "ascending");
        m.put("asending", "ascending");
        m.put("hostol", "hostel");
        m.put("hostal", "hostel");
        m.put("tendr", "tender");
        m.put("tendor", "tender");
        m.put("depost", "deposit");
        m.put("deposite", "deposit");
        m.put("withold", "withheld");
        m.put("submited", "submitted");
        m.put("proejct", "project");
        m.put("projct", "project");
        m.put("compleated", "completed");
        m.put("complted", "completed");
        m.put("updt", "updated");
        m.put("upadted", "updated");
        m.put("updted", "updated");
        m.put("detials", "details");
        m.put("deatils", "details");
        m.put("reocrds", "records");
        m.put("recods", "records");
        m.put("serach", "search");
        m.put("serch", "search");
        m.put("sercha", "search");
        m.put("bil", "bill");
        m.put("bils", "bills");
        return m;
    }

    public static String normalizeTypos(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String clean = raw.toLowerCase(Locale.ENGLISH).replaceAll("\\s+", " ").trim();
        String[] words = clean.split(" ");
        for (int i = 0; i < words.length; i++) {
            String stripped = words[i].replaceAll("[^a-z0-9/\\-]", "");
            String replacement = TYPO_MAP.get(stripped);
            if (replacement != null) {
                words[i] = words[i].replace(stripped, replacement);
            }
        }
        return String.join(" ", words);
    }

    @Transactional(readOnly = true)
    public List<Project> searchProjectsMultiWord(List<String> tokens, Map<String, String> deptMap, int limit) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        List<String> matchingDeptIds = findMatchingDeptIds(tokens, deptMap);
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Project> cq = cb.createQuery(Project.class);
        Root<Project> root = cq.from(Project.class);
        Join<Object, Object> loc = root.join("locations", JoinType.LEFT);

        List<Predicate> tokenOrs = new ArrayList<>();
        for (String tok : tokens) {
            String pattern = "%" + tok.toLowerCase(Locale.ENGLISH) + "%";
            tokenOrs.add(cb.or(
                    cb.like(cb.lower(cb.coalesce(root.get("tenderId"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("packageNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("noticeNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("workOrderNumber"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("nameOfWork"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("refPerson"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("relatedTo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("remarks"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(loc.get("schoolName"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(loc.get("villageName"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(loc.get("district"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(loc.get("taluka"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(loc.get("block"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(loc.get("head"), "")), pattern)
            ));
        }
        if (!matchingDeptIds.isEmpty()) {
            tokenOrs.add(root.get("departmentName").in(matchingDeptIds));
        }

        Predicate activePred = cb.or(cb.isNull(root.get("archivedToNewTender")), cb.isFalse(root.get("archivedToNewTender")));
        cq.select(root).distinct(true)
                .where(cb.and(activePred, cb.or(tokenOrs.toArray(new Predicate[0]))))
                .orderBy(cb.desc(root.get("id")));

        List<Project> candidates = entityManager.createQuery(cq).setMaxResults(MAX_CANDIDATES).getResultList();
        return rankByTokenScore(candidates, tokens, p -> projectSearchBlob(p, deptMap), limit);
    }

    @Transactional(readOnly = true)
    public List<RaBill> searchRaBillsMultiWord(List<String> tokens, int limit) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<RaBill> cq = cb.createQuery(RaBill.class);
        Root<RaBill> root = cq.from(RaBill.class);
        Join<Object, Object> proj = root.join("project", JoinType.LEFT);

        List<Predicate> tokenOrs = new ArrayList<>();
        for (String tok : tokens) {
            String pattern = "%" + tok.toLowerCase(Locale.ENGLISH) + "%";
            tokenOrs.add(cb.or(
                    cb.like(cb.lower(cb.coalesce(root.get("raBillNumber"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("nameOfAgency"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("billCheckPersonName"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("remarks"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("status"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("tenderId"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("packageNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("noticeNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("workOrderNumber"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("nameOfWork"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("refPerson"), "")), pattern)
            ));
        }
        cq.select(root).distinct(true)
                .where(cb.or(tokenOrs.toArray(new Predicate[0])))
                .orderBy(cb.desc(root.get("updatedAt")), cb.desc(root.get("id")));

        List<RaBill> candidates = entityManager.createQuery(cq).setMaxResults(MAX_CANDIDATES).getResultList();
        return rankByTokenScore(candidates, tokens, this::raBillSearchBlob, limit);
    }

    @Transactional(readOnly = true)
    public List<NewTender> searchNewTendersMultiWord(List<String> tokens, Map<String, String> deptMap, int limit) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        List<String> matchingDeptIds = findMatchingDeptIds(tokens, deptMap);
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<NewTender> cq = cb.createQuery(NewTender.class);
        Root<NewTender> root = cq.from(NewTender.class);

        List<Predicate> tokenOrs = new ArrayList<>();
        for (String tok : tokens) {
            String pattern = "%" + tok.toLowerCase(Locale.ENGLISH) + "%";
            tokenOrs.add(cb.or(
                    cb.like(cb.lower(cb.coalesce(root.get("tenderId"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("packageNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("noticeNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("nameOfWork"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("refPerson"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("relatedTo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("ourPosition"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("remarks"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("tfDdInFavourOf"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("emdDdInFavourOf"), "")), pattern)
            ));
        }
        if (!matchingDeptIds.isEmpty()) {
            tokenOrs.add(root.get("departmentName").in(matchingDeptIds));
        }

        cq.select(root).distinct(true)
                .where(cb.and(cb.isNull(root.get("awardedProjectId")), cb.or(tokenOrs.toArray(new Predicate[0]))))
                .orderBy(cb.desc(root.get("id")));

        List<NewTender> candidates = entityManager.createQuery(cq).setMaxResults(MAX_CANDIDATES).getResultList();
        return rankByTokenScore(candidates, tokens, t -> tenderSearchBlob(t, deptMap), limit);
    }

    @Transactional(readOnly = true)
    public List<ProjectDeposit> searchDepositsMultiWord(List<String> tokens, int limit) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<ProjectDeposit> cq = cb.createQuery(ProjectDeposit.class);
        Root<ProjectDeposit> root = cq.from(ProjectDeposit.class);
        Join<Object, Object> proj = root.join("project", JoinType.LEFT);

        List<Predicate> tokenOrs = new ArrayList<>();
        for (String tok : tokens) {
            String pattern = "%" + tok.toLowerCase(Locale.ENGLISH) + "%";
            tokenOrs.add(cb.or(
                    cb.like(cb.lower(cb.coalesce(root.get("depositType"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("status"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(root.get("remarks"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("tenderId"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("packageNo"), "")), pattern),
                    cb.like(cb.lower(cb.coalesce(proj.get("nameOfWork"), "")), pattern)
            ));
        }
        Predicate positive = cb.and(cb.isNotNull(root.get("amount")), cb.greaterThan(root.get("amount"), java.math.BigDecimal.ZERO));
        cq.select(root).distinct(true)
                .where(cb.and(positive, cb.or(tokenOrs.toArray(new Predicate[0]))))
                .orderBy(cb.desc(root.get("updatedAt")), cb.desc(root.get("id")));

        List<ProjectDeposit> candidates = entityManager.createQuery(cq).setMaxResults(MAX_CANDIDATES).getResultList();
        return rankByTokenScore(candidates, tokens, this::depositSearchBlob, limit);
    }

    private <T> List<T> rankByTokenScore(List<T> candidates, List<String> tokens, java.util.function.Function<T, String> blobFn, int limit) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<Map.Entry<Integer, T>> scored = new ArrayList<>();
        int bestScore = 0;
        for (T item : candidates) {
            String blob = blobFn.apply(item);
            int score = 0;
            for (String tok : tokens) {
                if (blob.contains(tok)) {
                    score += tok.matches(".*\\d.*") ? 3 : 1;
                }
            }
            if (score > 0) {
                scored.add(Map.entry(score, item));
                if (score > bestScore) {
                    bestScore = score;
                }
            }
        }
        int minAcceptable = tokens.size() >= 2 && bestScore >= 2 ? Math.min(bestScore, 2) : 1;
        return scored.stream()
                .filter(e -> e.getKey() >= minAcceptable)
                .sorted(Comparator.<Map.Entry<Integer, T>>comparingInt(Map.Entry::getKey).reversed())
                .limit(Math.max(1, limit))
                .map(Map.Entry::getValue)
                .toList();
    }

    private List<String> findMatchingDeptIds(List<String> tokens, Map<String, String> deptMap) {
        List<String> ids = new ArrayList<>();
        deptMap.forEach((id, name) -> {
            String lower = name.toLowerCase(Locale.ENGLISH);
            for (String tok : tokens) {
                if (tok.length() >= 4 && lower.contains(tok)) {
                    ids.add(id);
                    break;
                }
            }
        });
        return ids;
    }

    private String projectSearchBlob(Project p, Map<String, String> deptMap) {
        StringBuilder sb = new StringBuilder();
        sb.append(safe(p.getTenderId())).append(' ')
                .append(safe(p.getPackageNo())).append(' ')
                .append(safe(p.getNoticeNo())).append(' ')
                .append(safe(p.getWorkOrderNumber())).append(' ')
                .append(safe(p.getNameOfWork())).append(' ')
                .append(safe(p.getRefPerson())).append(' ')
                .append(safe(p.getRelatedTo())).append(' ')
                .append(safe(p.getRemarks())).append(' ')
                .append(p.getDepartmentName() != null ? deptMap.getOrDefault(p.getDepartmentName().trim(), p.getDepartmentName()) : "");
        if (p.getLocations() != null) {
            for (ProjectLocation loc : p.getLocations()) {
                sb.append(' ').append(safe(loc.getSchoolName()))
                        .append(' ').append(safe(loc.getVillageName()))
                        .append(' ').append(safe(loc.getDistrict()))
                        .append(' ').append(safe(loc.getTaluka()))
                        .append(' ').append(safe(loc.getBlock()))
                        .append(' ').append(safe(loc.getHead()));
            }
        }
        return sb.toString().toLowerCase(Locale.ENGLISH);
    }

    private String raBillSearchBlob(RaBill b) {
        StringBuilder sb = new StringBuilder();
        sb.append(safe(b.getRaBillNumber())).append(' ')
                .append(safe(b.getNameOfAgency())).append(' ')
                .append(safe(b.getBillCheckPersonName())).append(' ')
                .append(safe(b.getRemarks())).append(' ')
                .append(safe(b.getStatus()));
        if (b.getProject() != null) {
            sb.append(' ').append(safe(b.getProject().getTenderId()))
                    .append(' ').append(safe(b.getProject().getPackageNo()))
                    .append(' ').append(safe(b.getProject().getNoticeNo()))
                    .append(' ').append(safe(b.getProject().getWorkOrderNumber()))
                    .append(' ').append(safe(b.getProject().getNameOfWork()))
                    .append(' ').append(safe(b.getProject().getRefPerson()));
        }
        return sb.toString().toLowerCase(Locale.ENGLISH);
    }

    private String tenderSearchBlob(NewTender t, Map<String, String> deptMap) {
        return (safe(t.getTenderId()) + " " + safe(t.getPackageNo()) + " " + safe(t.getNoticeNo()) + " "
                + safe(t.getNameOfWork()) + " " + safe(t.getRefPerson()) + " " + safe(t.getRelatedTo()) + " "
                + safe(t.getOurPosition()) + " " + safe(t.getRemarks()) + " "
                + safe(t.getTfDdInFavourOf()) + " " + safe(t.getEmdDdInFavourOf()) + " "
                + (t.getDepartmentName() != null ? deptMap.getOrDefault(t.getDepartmentName().trim(), t.getDepartmentName()) : ""))
                .toLowerCase(Locale.ENGLISH);
    }

    private String depositSearchBlob(ProjectDeposit d) {
        StringBuilder sb = new StringBuilder();
        sb.append(safe(d.getDepositType())).append(' ')
                .append(safe(d.getStatus())).append(' ')
                .append(safe(d.getRemarks()));
        if (d.getProject() != null) {
            sb.append(' ').append(safe(d.getProject().getTenderId()))
                    .append(' ').append(safe(d.getProject().getPackageNo()))
                    .append(' ').append(safe(d.getProject().getNameOfWork()));
        }
        return sb.toString().toLowerCase(Locale.ENGLISH);
    }

    private String safe(String s) {
        return s != null ? s : "";
    }
}
