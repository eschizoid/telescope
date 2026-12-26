package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.format.DateTimeFormatter;

/**
 * The chain {@link FormatBenchmark} measures, writing a date through a {@link DateTimeFormatter}
 * constant and an amount through a static method, whose code telescope-codegen writes.
 */
public interface FmtMappers {
  /** The date pattern every row formats in. */
  String DATE_PATTERN = "dd.MM.yyyy";

  /** The number pattern every row formats in. */
  String AMOUNT_PATTERN = "$#,##0.00";

  /** Safe to share between threads, so a chain may call it as a constant. */
  DateTimeFormatter DATE = DateTimeFormatter.ofPattern(DATE_PATTERN);

  Mapper<FmtOrder, FmtOrderDto> DTO = map(FmtOrder.class)
    .to(FmtOrderDto.class)
    .set(FmtOrderDto::shipDate)
    .from(FmtOrder::shipDate, DATE::format)
    .set(FmtOrderDto::total)
    .from(FmtOrder::total, FmtMappers::amount);

  /**
   * {@code amount} written in {@link #AMOUNT_PATTERN}. A {@link DecimalFormat} keeps state while it
   * formats, so each call makes its own, as MapStruct's {@code numberFormat} does.
   */
  static String amount(final BigDecimal amount) {
    final var format = new DecimalFormat(AMOUNT_PATTERN);
    format.setParseBigDecimal(true);
    return format.format(amount);
  }

  /**
   * The same chain in a nested class, for which no code is written, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<FmtOrder, FmtOrderDto> DTO = map(FmtOrder.class)
      .to(FmtOrderDto.class)
      .set(FmtOrderDto::shipDate)
      .from(FmtOrder::shipDate, DATE::format)
      .set(FmtOrderDto::total)
      .from(FmtOrder::total, FmtMappers::amount);
  }
}
