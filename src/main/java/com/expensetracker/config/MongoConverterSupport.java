package com.expensetracker.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.bson.types.Decimal128;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.convert.DefaultDbRefResolver;
import org.springframework.data.mongodb.core.convert.DefaultMongoTypeMapper;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

/**
 * Shared mapping rules for both Mongo stacks.
 * <ul>
 *   <li>BigDecimal  &lt;-&gt; Decimal128 (exact money, server-side $sum works).</li>
 *   <li>LocalDate   &lt;-&gt; "yyyy-MM-dd" string: timezone-independent and sorts/range-queries lexicographically.</li>
 *   <li>No "_class" type hints written into documents.</li>
 * </ul>
 */
final class MongoConverterSupport {

    private MongoConverterSupport() {
    }

    static MappingMongoConverter converter(MongoDatabaseFactory factory) {
        MongoCustomConversions conversions = MongoCustomConversions.create(adapter -> {
            adapter.registerConverter(new BigDecimalToDecimal128());
            adapter.registerConverter(new Decimal128ToBigDecimal());
            adapter.registerConverter(new LocalDateToString());
            adapter.registerConverter(new StringToLocalDate());
        });
        MongoMappingContext context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        context.setAutoIndexCreation(false); // indexes are created explicitly (master initializer / tenant provisioner)
        context.afterPropertiesSet();
        MappingMongoConverter converter = new MappingMongoConverter(new DefaultDbRefResolver(factory), context);
        converter.setCustomConversions(conversions);
        converter.setTypeMapper(new DefaultMongoTypeMapper(null));
        converter.afterPropertiesSet();
        return converter;
    }

    @WritingConverter
    static class BigDecimalToDecimal128 implements Converter<BigDecimal, Decimal128> {
        @Override
        public Decimal128 convert(BigDecimal source) {
            return new Decimal128(source);
        }
    }

    @ReadingConverter
    static class Decimal128ToBigDecimal implements Converter<Decimal128, BigDecimal> {
        @Override
        public BigDecimal convert(Decimal128 source) {
            return source.bigDecimalValue();
        }
    }

    @WritingConverter
    static class LocalDateToString implements Converter<LocalDate, String> {
        @Override
        public String convert(LocalDate source) {
            return source.toString();
        }
    }

    @ReadingConverter
    static class StringToLocalDate implements Converter<String, LocalDate> {
        @Override
        public LocalDate convert(String source) {
            return LocalDate.parse(source);
        }
    }
}
