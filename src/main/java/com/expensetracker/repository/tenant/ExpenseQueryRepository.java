package com.expensetracker.repository.tenant;

import com.expensetracker.entity.Expense;
import com.expensetracker.entity.ExpenseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Repository;

/** Aggregation and bulk operations on the current tenant's expenses collection (database chosen by TenantContext). */
@Repository
public class ExpenseQueryRepository {

    public record Totals(BigDecimal total, long count) {
    }

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("expenseDate"), Sort.Order.desc("createdAt"));

    private final MongoTemplate tenantMongoTemplate;

    public ExpenseQueryRepository(@Qualifier("tenantMongoTemplate") MongoTemplate tenantMongoTemplate) {
        this.tenantMongoTemplate = tenantMongoTemplate;
    }

    public Totals totalsBetween(LocalDate from, LocalDate toExclusive, ExpenseType type) {
        Aggregation agg = Aggregation.newAggregation(
                Aggregation.match(activeInRange(from, toExclusive, type)),
                Aggregation.group().sum("amount").as("total").count().as("count"));
        Document result = tenantMongoTemplate.aggregate(agg, Expense.class, Document.class).getUniqueMappedResult();
        if (result == null) {
            return new Totals(BigDecimal.ZERO.setScale(2), 0L);
        }
        Object total = result.get("total");
        BigDecimal sum = switch (total) {
            case Decimal128 d -> d.bigDecimalValue();
            case Number n -> new BigDecimal(n.toString());
            case null, default -> BigDecimal.ZERO;
        };
        return new Totals(sum.setScale(2, java.math.RoundingMode.HALF_UP), ((Number) result.get("count")).longValue());
    }

    /** Rows missing the flags (older data) count as active/not-deleted, hence "ne true" rather than "is false". */
    private static Criteria activeInRange(LocalDate from, LocalDate toExclusive, ExpenseType type) {
        return new Criteria().andOperator(
                Criteria.where("expenseDate").gte(from).lt(toExclusive),
                Criteria.where("trashed").ne(true),
                Criteria.where("deleted").ne(true),
                typeCriteria(type));
    }

    private static Criteria typeCriteria(ExpenseType type) {
        if (type == ExpenseType.DAILY) {
            return new Criteria().orOperator(
                    Criteria.where("expenseType").is(ExpenseType.DAILY),
                    Criteria.where("expenseType").exists(false));
        }
        return Criteria.where("expenseType").is(type);
    }

    public List<Expense> findActiveInRange(LocalDate from, LocalDate toExclusive, ExpenseType type) {
        return tenantMongoTemplate.find(new Query(activeInRange(from, toExclusive, type)).with(NEWEST_FIRST), Expense.class);
    }

    /** Trashed, not yet permanently deleted, and still inside the retention window. */
    public List<Expense> findTrashed(Instant notBefore, ExpenseType type) {
        Criteria c = new Criteria().andOperator(
                Criteria.where("trashed").is(true),
                Criteria.where("deleted").ne(true),
                Criteria.where("trashedAt").gt(notBefore),
                typeCriteria(type));
        return tenantMongoTemplate.find(new Query(c).with(NEWEST_FIRST), Expense.class);
    }

    /** "Clear all": moves every active expense of the CURRENT tenant to Trash. Nothing is removed from MongoDB. */
    public long trashAllActive(Instant now, ExpenseType type) {
        Criteria c = new Criteria().andOperator(
                Criteria.where("trashed").ne(true),
                Criteria.where("deleted").ne(true),
                typeCriteria(type));
        return tenantMongoTemplate.updateMulti(new Query(c),
                new Update().set("trashed", true).set("trashedAt", now).set("updatedAt", now), Expense.class).getModifiedCount();
    }

    /** Marks trashed rows older than the cutoff as permanently deleted (isDeleted=true; rows are kept). */
    public long markExpiredTrashDeleted(Instant cutoff, Instant now) {
        Criteria c = Criteria.where("trashed").is(true).and("deleted").ne(true).and("trashedAt").lte(cutoff);
        return tenantMongoTemplate.updateMulti(new Query(c),
                new Update().set("deleted", true).set("deletedAt", now).set("updatedAt", now), Expense.class).getModifiedCount();
    }
}
