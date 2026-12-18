package demo.pi.tests;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Csv;
import demo.pi.core.Hex;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;

/**
 * Database-free checks. Every expected value in this file was worked out by hand from the rules
 * (not by running the code): for example 1,234.56 is 1234 * 100 + 56 = 123456 cents, 10000 bp of
 * 35 is 35, February 2026 has 28 days, and so on. Do not "fix" an expected value to match the code;
 * a mismatch is a finding.
 */
public final class CoreTest {
    private static final String VALIDATION = PiException.VALIDATION;
    private static final String LIMIT = PiException.LIMIT;

    private CoreTest() {
    }

    public static void run(TestBase t) throws Exception {
        money(t);
        csv(t);
        validate(t);
        clock(t);
        hex(t);
        Clock.clearFixed();
    }

    // ------------------------------------------------------------------ Money

    private static void money(TestBase t) {
        t.begin("CoreTest money");
        // hand-worked: 1234 dollars is 123400 cents, plus 56 cents
        t.sameNum(123456L, Money.parse("1,234.56"), "parse with a thousands separator");
        t.sameNum(1200L, Money.parse("$12"), "parse with a dollar sign and no cents");
        t.sameNum(750L, Money.parse("7.5"), "one decimal digit means tenths");
        t.sameNum(-310L, Money.parse("-3.10"), "parse a negative amount");
        t.sameNum(99999999999999L, Money.parse("999,999,999,999.99"), "parse the largest accepted amount");
        t.sameNum(1L, Money.parsePositive("0.01", "Amount"), "parsePositive accepts one cent");

        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parse("");
            }
        }, "parse refuses an empty amount");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parse("1,00");
            }
        }, "parse refuses a misplaced thousands separator");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parse("12.345");
            }
        }, "parse refuses three decimal digits");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parse("1000000000000");
            }
        }, "parse refuses 13 digits without separators");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parse("1,000,000,000,000.00");
            }
        }, "parse refuses one more than the maximum");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parsePositive("0", "Amount");
            }
        }, "parsePositive refuses zero");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Money.parseNonNegative("-1", "Amount");
            }
        }, "parseNonNegative refuses a negative amount");

        // format: 123456 cents is 1,234.56; 5 cents is 0.05; -1234567 cents is -12,345.67
        t.same("1,234.56", Money.format(123456L), "format groups thousands");
        t.same("0.05", Money.format(5L), "format pads cents to two digits");
        t.same("0.00", Money.format(0L), "format zero");
        t.same("-12,345.67", Money.format(-1234567L), "format a negative amount");
        t.same("1,000,000.00", Money.format(100000000L), "format a million with two groups");

        // mulBp: (cents * bp + 5000) / 10000, half up
        t.sameNum(35L, Money.mulBp(10000L, 35L), "10000 cents at 35 bp is 35 cents");
        t.sameNum(1L, Money.mulBp(1L, 5000L), "half of one cent rounds up to one");
        t.sameNum(0L, Money.mulBp(1L, 4999L), "just under half of one cent rounds to zero");
        t.sameNum(9999L, Money.mulBp(9999L, 10000L), "100 percent returns the same amount");
        t.sameNum(12345L, Money.mulBp(12345L, 10000L), "rate of 10000 bp is identity");

        t.expectCode(LIMIT, new TestBase.Action() {
            public void run() {
                Money.mulBp(Long.MAX_VALUE / 2L, 3L);
            }
        }, "mulBp refuses an overflowing product");
        boolean threw = false;
        try {
            Money.mulBp(-1L, 10L);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        t.ok(threw, "mulBp refuses a negative argument");

        // split: 10 over 3 is 4, 3, 3 (remainder to the first parts)
        long[] parts = Money.split(10L, 3);
        t.sameNum(3L, parts.length, "split returns n parts");
        t.sameNum(4L, parts[0], "split first part gets the remainder");
        t.sameNum(3L, parts[1], "split second part");
        t.sameNum(3L, parts[2], "split third part");
        long[] even = Money.split(100L, 4);
        t.ok(even[0] == 25L && even[1] == 25L && even[2] == 25L && even[3] == 25L, "split 100 over 4 is even");
        long[] zero = Money.split(0L, 2);
        t.ok(zero[0] == 0L && zero[1] == 0L, "split zero gives zero parts");
        long[] one = Money.split(7L, 1);
        t.sameNum(7L, one[0], "split into one part keeps the total");
        threw = false;
        try {
            Money.split(5L, 0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        t.ok(threw, "split refuses zero parts");

        t.sameNum(5L, Money.add(2L, 3L), "add two amounts");
        t.expectCode(LIMIT, new TestBase.Action() {
            public void run() {
                Money.add(Long.MAX_VALUE, 1L);
            }
        }, "add refuses overflow");
    }

    // ------------------------------------------------------------------ Csv

    private static void csv(TestBase t) {
        t.begin("CoreTest csv");
        t.same("abc", Csv.escape("abc"), "plain text is not quoted");
        t.same("\"a,b\"", Csv.escape("a,b"), "a comma forces quotes");
        t.same("\"say \"\"hi\"\"\"", Csv.escape("say \"hi\""), "quotes are doubled inside quotes");
        t.same("\"x\r\ny\"", Csv.escape("x\r\ny"), "CRLF forces quotes and is kept");
        t.same("\"a\nb\"", Csv.escape("a\nb"), "LF forces quotes");
        t.same("", Csv.escape(null), "null is an empty cell");
        t.same("'=1+1", Csv.escape("=1+1"), "a leading equals sign gets an apostrophe");
        t.same("'+5", Csv.escape("+5"), "a leading plus sign gets an apostrophe");
        t.same("'@cmd", Csv.escape("@cmd"), "a leading at sign gets an apostrophe");
        t.same("'\tx", Csv.escape("\tx"), "a leading tab gets an apostrophe");
        t.same("'-x", Csv.escape("-x"), "a minus sign before a letter gets an apostrophe");
        t.same("'-", Csv.escape("-"), "a lone minus sign gets an apostrophe");
        t.same("-5", Csv.escape("-5"), "a minus sign before a digit is a number, no apostrophe");
        t.same("-.5", Csv.escape("-.5"), "a minus sign before a decimal point is a number");
        t.same("\"12,5\"", Csv.escape("12,5"), "a number with a comma is quoted");
        // hand-worked row: a, "b,c", '=2 then CRLF
        t.same("a,\"b,c\",'=2\r\n", Csv.row(new String[] {"a", "b,c", "=2"}), "row joins cells and ends with CRLF");
    }

    // ------------------------------------------------------------------ Validate

    private static void validate(TestBase t) {
        t.begin("CoreTest validate");
        t.same("bob.smith", Validate.username("  Bob.Smith "), "user name is trimmed and lower-cased");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.username("ab");
            }
        }, "user name shorter than three characters is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.username("1abc");
            }
        }, "user name starting with a digit is refused");

        t.same("TX", Validate.state(" tx "), "state is trimmed and upper-cased");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.state("T1");
            }
        }, "state with a digit is refused");

        t.same("12345", Validate.postal("12345"), "five-digit postal code");
        t.same("12345-6789", Validate.postal("12345-6789"), "nine-digit postal code");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.postal("1234");
            }
        }, "four-digit postal code is refused");

        t.sameNum(5L, Validate.intRange("5", "Count", 1, 10), "integer inside the range");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.intRange("11", "Count", 1, 10);
            }
        }, "integer above the range is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.intRange("x", "Count", 1, 10);
            }
        }, "non-number is refused");

        t.sameNum(42L, Validate.id("42", "Id"), "valid id");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.id("0", "Id");
            }
        }, "zero id is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.id("abc", "Id");
            }
        }, "non-numeric id is refused");

        t.same("ok", Validate.required(" ok ", "Name", 10), "required trims");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.required("   ", "Name", 10);
            }
        }, "blank required text is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.required("12345678901", "Name", 10);
            }
        }, "required text longer than the limit is refused");
        t.same(null, Validate.optional("   ", "Note", 10), "blank optional text is null");
        t.same("x", Validate.optional(" x ", "Note", 10), "optional text is trimmed");

        t.same("a@b.co", Validate.email("a@b.co", false), "simple email");
        t.same(null, Validate.email("", false), "absent optional email is null");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.email("a@b", false);
            }
        }, "email without a dotted domain is refused");
        t.same("555-0100", Validate.phone("555-0100", false), "seven-digit phone");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.phone("12", false);
            }
        }, "short phone is refused");

        Map in = new HashMap();
        in.put("k", "  v ");
        t.same("v", Validate.get(in, "k"), "get trims the value");
        t.same("", Validate.get(in, "missing"), "get of a missing key is empty");
        t.same("", Validate.get(null, "k"), "get on a null map is empty");

        String[] allowed = {"A", "B"};
        t.same("B", Validate.oneOf("B", "Choice", allowed), "value in the list");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Validate.oneOf("C", "Choice", new String[] {"A", "B"});
            }
        }, "value outside the list is refused");
        t.ok(Validate.isOneOf("A", allowed), "isOneOf finds a member");
        t.ok(!Validate.isOneOf(null, allowed), "isOneOf of null is false");
    }

    // ------------------------------------------------------------------ Clock

    private static void clock(TestBase t) {
        t.begin("CoreTest clock");
        Date jan5 = Clock.parseDate("2026-01-05", "Date");
        Clock.setFixed(jan5);
        t.sameNum(jan5.getTime(), Clock.now().getTime(), "a fixed clock returns the fixed instant");
        Clock.clearFixed();

        t.same("2026-01-05", Clock.formatDate(jan5), "parseDate and formatDate round trip");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Clock.parseDate("2026-02-30", "Date");
            }
        }, "February 30 is refused (non-lenient)");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Clock.parseDate("2026-2-1", "Date");
            }
        }, "a date without two-digit month and day is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Clock.parseDate("2026/01/01", "Date");
            }
        }, "a date with slashes is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                Clock.parseDate("", "Date");
            }
        }, "an empty date is refused");

        // month ends: Calendar.add clamps to the last day of the target month
        t.same("2026-02-28", Clock.formatDate(Clock.addMonths(Clock.parseDate("2026-01-31", "d"), 1)),
                "Jan 31 plus one month is Feb 28 in a common year");
        t.same("2024-02-29", Clock.formatDate(Clock.addMonths(Clock.parseDate("2024-01-31", "d"), 1)),
                "Jan 31 plus one month is Feb 29 in a leap year");
        t.same("2026-02-28", Clock.formatDate(Clock.addMonths(Clock.parseDate("2026-03-31", "d"), -1)),
                "Mar 31 minus one month is Feb 28");
        t.same("2027-01-15", Clock.formatDate(Clock.addMonths(Clock.parseDate("2026-01-15", "d"), 12)),
                "twelve months moves the year");
        t.same("2026-03-01", Clock.formatDate(Clock.addDays(Clock.parseDate("2026-02-28", "d"), 1)),
                "one day after Feb 28 in a common year");
        t.same("2024-02-29", Clock.formatDate(Clock.addDays(Clock.parseDate("2024-02-28", "d"), 1)),
                "one day after Feb 28 in a leap year");

        // daysBetween: Jan has 31 days, Feb 2026 has 28, so Jan 1 to Mar 1 is 31 + 28 = 59
        t.sameNum(59L, Clock.daysBetween(Clock.parseDate("2026-01-01", "d"), Clock.parseDate("2026-03-01", "d")),
                "Jan 1 to Mar 1 2026 is 59 days");
        t.sameNum(-59L, Clock.daysBetween(Clock.parseDate("2026-03-01", "d"), Clock.parseDate("2026-01-01", "d")),
                "a later first date gives a negative count");
        t.sameNum(2L, Clock.daysBetween(Clock.parseDate("2024-02-28", "d"), Clock.parseDate("2024-03-01", "d")),
                "Feb 28 to Mar 1 2024 crosses the leap day: 2 days");
        Date late = Clock.addMinutes(jan5, 23 * 60);
        t.sameNum(1L, Clock.daysBetween(late, Clock.addDays(jan5, 1)),
                "23:00 on Jan 5 to midnight Jan 6 counts as one calendar day");

        t.same("2026-01-05 01:30:00 UTC", Clock.formatStamp(Clock.addMinutes(jan5, 90)), "formatStamp shows UTC");
        t.same("2026-01-05 00:00:00 UTC", Clock.formatStamp(Clock.startOfDay(Clock.addMinutes(jan5, 754))),
                "startOfDay drops the time (754 minutes is 12:34)");
        t.same("2026-01-06", Clock.formatDate(Clock.addMinutes(jan5, 1440)), "1440 minutes is one day");
        t.sameNum(2026L, Clock.yearOf(Clock.parseDate("2026-12-31", "d")), "yearOf");
    }

    // ------------------------------------------------------------------ Hex

    private static void hex(TestBase t) {
        t.begin("CoreTest hex");
        t.same("0001ff", Hex.toHex(new byte[] {0, 1, (byte) 0xff}), "toHex is lower-case, two digits per byte");
        t.same("", Hex.toHex(new byte[0]), "empty array gives empty text");
        byte[] back = Hex.fromHex("0001ff");
        t.ok(back.length == 3 && (back[2] & 0xff) == 255 && back[1] == 1, "fromHex reads each byte");
        t.same("deadbeef", Hex.toHex(Hex.fromHex("DEADbeef")), "upper and lower digits both read");
        String digest = "0c60c80f961f0e71f3a9b524af6012062fe037a6";
        t.same(digest, Hex.toHex(Hex.fromHex(digest)), "round trip of a 20-byte value");
        boolean threw = false;
        try {
            Hex.fromHex("abc");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        t.ok(threw, "odd-length hex is refused");
        threw = false;
        try {
            Hex.fromHex("zz");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        t.ok(threw, "non-hex digits are refused");
    }
}
