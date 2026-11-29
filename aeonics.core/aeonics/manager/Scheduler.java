package aeonics.manager;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import aeonics.entity.Entity;
import aeonics.entity.Registry;
import aeonics.template.Item;
import aeonics.util.Internal;
import aeonics.util.Snapshotable;
import aeonics.util.StringUtils;

/**
 * Manages execution of scheduled tasks. The scheduler will inspect the {@link Registry} for all {@link Cron} and will run them accordingly.
 * <p>It is not expected that the scheduler have a precision smaller than 1 second.</p>
 */
public abstract class Scheduler extends Manager.Type
{
	/**
	 * A named scheduled task
	 */
	public static class Task implements Consumer<ZonedDateTime>
	{
		private Consumer<ZonedDateTime> c = null;
		private Runnable r = null;
		
		private String name = "";
		public String name() { return name; }
		public Task name(String value) { this.name = value; return this; }
		
		private Task() { }
		
		public void accept(ZonedDateTime time)
		{
			if( c != null ) c.accept(time);
			else if( r != null ) r.run();
		}
		
		public static Task of(String name, Runnable task) { Task t = new Task(); t.name(name); t.r = task; return t; }
		public static Task of(String name, Consumer<ZonedDateTime> task) { Task t = new Task(); t.name(name); t.c = task; return t; }
		public static Task of(Runnable task) { Task t = new Task(); t.name(""); t.r = task; return t; }
		public static Task of(Consumer<ZonedDateTime> task) { Task t = new Task(); t.name(""); t.c = task; return t; }
	}
	
	/**
	 * Hardcoded manager type
	 */
	public final Class<? extends Manager.Type> manager() { return Scheduler.class; }
	
	/**
	 * Returns the current active instance of this manager type.
	 * @return the current active instance of this manager type
	 */
	public static Scheduler get() { return Manager.of(Scheduler.class); }
	
	/**
	 * A task that should be executed at regular interval. The recurrence is defined by a RFC-5545 compliant "RRULE" and "DTSTART".
	 */
	public abstract static class Cron extends Item<Cron.Type>
	{
		/**
		 * Checks a scheduling rule as defined by the "RRULE" component of RFC-5545, optionally with a DTSTART line, before it is used.
		 * A null or blank rule means no schedule and is accepted; any other rule must be accepted by the parser.
		 * @param rule the scheduling rule
		 * @throws RuntimeException if the parser refuses the rule
		 */
		public static void check(String rule)
		{
			if( rule == null || rule.isBlank() ) return;
			new RRULE(rule, null);
		}
		
		/**
		 * Returns the rule with a DTSTART line for the specified start, unless it gives a start already, so that the
		 * rule alone holds the whole series. A null or blank rule is returned as is.
		 * @param rule the scheduling rule
		 * @param start the start of the series when the rule gives none
		 * @return the rule with its start
		 * @throws RuntimeException if the parser refuses the rule
		 */
		public static String anchor(String rule, ZonedDateTime start)
		{
			if( rule == null || rule.isBlank() || new RRULE(rule, null).start() != null ) return rule;
			return "DTSTART;TZID=" + start.getZone().getId() + ":" + start.toLocalDateTime().format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")) + "\n" + rule.strip();
		}
		
		@SuppressWarnings("unchecked")
		public static class Type extends Entity implements Consumer<ZonedDateTime>
		{
			/**
			 * Cron tasks are internal by default. Like any internal entity, a cron is removed from the {@link Registry}
			 * only once its owner cleared that flag.
			 */
			{ internal(true); }
			
			/**
			 * Grab the task name (user defined) instead of the Cron object name, if applicable
			 */
			@Override
			public String name()
			{
				if( this.task instanceof Task )
					return ((Task)this.task).name();
				else
					return super.name();
			}
			
			/**
			 * Cron tasks are code: they are never included in snapshots
			 */
			@Override
			public Snapshotable.SnapshotMode snapshotMode() { return SnapshotMode.NONE; }
			
			/**
			 * This method will be called by the scheduler when the tasks should run.
			 */
			@Internal
			public void accept(ZonedDateTime time) { if( task != null ) task.accept(time); }
			
			/**
			 * The task to execute
			 */
			private Consumer<ZonedDateTime> task = null;
			
			/**
			 * Returns the task to execute
			 * @return the task to execute
			 */
			public Consumer<ZonedDateTime> task() { return task; }
			
			/**
			 * Sets the task to execute
			 * @param <R> this
			 * @param task the task to execute
			 * @return this for chaining
			 */
			public <R extends Type> R task(Consumer<ZonedDateTime> task)
			{
				this.task = task;
				return (R)this;
			}
			
			/**
			 * Start time for this scheduled task
			 */
			private ZonedDateTime start = null;
			
			/**
			 * Returns the origin point in time set for the {@link #rule()}. This is the equivalent of the "DTSTART" component of RFC-5545,
			 * used when the rule has no DTSTART line: a DTSTART line in the rule overrides it.
			 * @return the origin point in time set (may be null if not set)
			 */
			public ZonedDateTime start() { return start; }
			
			/**
			 * Sets the origin point in time for the {@link #rule()}. This is the equivalent of the "DTSTART" component of RFC-5545,
			 * used when the rule has no DTSTART line: a DTSTART line in the rule overrides it.
			 * @param <R> this
			 * @param start the origin point in time
			 * @return this for chaining
			 */
			public <R extends Type> R start(ZonedDateTime start) { this.start = start; reset(); return (R)this; }
			
			/**
			 * The scheduling rule
			 */
			private String rrule = null;
			
			/**
			 * Returns the scheduling rule as defined by the "RRULE" component of RFC-5545, optionally with a DTSTART line.
			 * @return the scheduling rule (may be null if not set)
			 */
			public String rule() { return rrule; }
			
			/**
			 * Sets the scheduling rule as defined by the "RRULE" component of RFC-5545, optionally with a DTSTART line that
			 * then overrides the {@link #start()}.
			 * <p>A rule that cannot be parsed is refused: the cron is parked with no schedule (no rule and no next
			 * occurrence) until a valid rule is set, and the error is thrown.</p>
			 * @param <R> this
			 * @param rrule the scheduling rule
			 * @return this for chaining
			 */
			public <R extends Type> R rule(String rrule)
			{
				try { check(rrule); }
				catch(RuntimeException e)
				{
					synchronized(this)
					{
						this.rrule = null;
						iterator = null;
						next = null;
					}
					throw e;
				}
				this.rrule = rrule;
				reset();
				return (R)this;
			}
			
			/**
			 * Hardcoded value of the entity category to the {@link Cron} class
			 */
			@Override
			public final String category() { return StringUtils.toLowerCase(Cron.class); }
			
			/**
			 * Resets and recomputes occurences of this task based on the {@link #rule()}.
			 * This will potentially reset the {@link #next(boolean)} occurence.
			 * @throws RuntimeException if the rule is refused: the cron is then parked with no schedule
			 * @see #next(boolean)
			 */
			public void reset()
			{
				String rr = rule();
				Consumer<ZonedDateTime> t = task();
				if( rr == null || t == null || rr.isBlank() )
				{
					next = null;
					iterator = null;
					return;
				}
				
				synchronized(this)
				{
					try
					{
						RRULE rrule = new RRULE(rr, start());
						ZonedDateTime from = rrule.start();
						if( from == null )
						{
							next = null;
							iterator = null;
							return;
						}
						ZonedDateTime now = ZonedDateTime.now().withNano(0).plusSeconds(rrule.freq == RRULE.Freq.SECONDLY ? 0 : 5);
						iterator = rrule.iterator(from.isAfter(now) ? from : now);
						next = iterator.next();
					}
					catch(RuntimeException e)
					{
						// a refused rule parks the cron with no schedule, rather than keeping the previous one
						this.rrule = null;
						iterator = null;
						next = null;
						throw e;
					}
				}
			}
			
			/**
			 * Returns the closest next occurence of this task as defined by {@link #rule()}. 
			 * <p>The next occurence might be in the past, meaning it is past due and should run asap.</p>
			 * <p>The next occurence may also be null which indicates that there are no further occurences at this time.</p>
			 * @param future if true, the next occurence should be computed in the future from now. If false, it should not move ahead to the next future occurence and may return a previousely computed occurence
			 * @return the next occurence of this task or null if there are no next occurences
			 */
			public ZonedDateTime next(boolean future)
			{
				// read once: a concurrent rule change may clear the iterator
				Iterator<ZonedDateTime> it = iterator;
				if( it == null ) return null;
				if( future )
				{
					ZonedDateTime now = ZonedDateTime.now().withNano(0);
					do { next = it.next(); }
					while( next != null && next.isBefore(now) );
				}
				return next;
			}
			
			/**
			 * The occurences iterator
			 */
			private Iterator<ZonedDateTime> iterator = null;
			
			/**
			 * The next occurence
			 */
			private ZonedDateTime next = null;
		}
	
		protected Class<? extends Cron.Type> defaultTarget() { return Cron.Type.class; }
		protected java.util.function.Supplier<? extends Cron.Type> defaultCreator() { return Cron.Type::new; }
		protected Class<? extends Cron> category() { return Cron.class; }
	}
	
	/**
	 * Schedules a task to run once at the specified time.
	 * If the time is past due, the task runs immediately.
	 * @param task the task to run, it will receive the current time when called
	 * @param time the time at which the task should run
	 */
	public abstract void at(Consumer<ZonedDateTime> task, ZonedDateTime time);
	
	/**
	 * Schedules a task to run once after the specified delay has elapsed.
	 * @param task the task to run, it will receive the current time when called
	 * @param delay the number of milliseconds of delay from the time of calling this method
	 */
	public void in(Consumer<ZonedDateTime> task, long delay)
	{
		at(task, ZonedDateTime.now().plus(delay, ChronoUnit.MILLIS));
	}
	
	/**
	 * Schedules a task to run at a specified time interval.
	 * @param task the task to run, it will receive the current time when called
	 * @param step the time interval
	 * @param unit the time unit
	 * @return the cron task
	 * @throws IllegalArgumentException if the step is less than 1 or is not a whole number of seconds, or the unit is ERAS or FOREVER
	 */
	public Scheduler.Cron.Type every(Consumer<ZonedDateTime> task, long step, final ChronoUnit unit)
	{
		return every(task, step, unit, ZonedDateTime.now().withNano(0));
	}
	
	/**
	 * Schedules a task to run at a specified time interval starting a the specified moment.
	 * <p>A step of seconds to half days is elapsed time, a half day being 12 hours. A step of days and longer follows
	 * the calendar in the zone of the start: a day may last 23 or 25 hours across a DST change, and a day that a month
	 * does not have is the last day of that month.</p>
	 * @param task the task to run, it will receive the current time when called
	 * @param step the time interval
	 * @param unit the time unit
	 * @param from the starting point in time
	 * @return the cron task
	 * @throws IllegalArgumentException if the step is less than 1 or is not a whole number of seconds, or the unit is ERAS or FOREVER
	 */
	public Scheduler.Cron.Type every(Consumer<ZonedDateTime> task, long step, final ChronoUnit unit, ZonedDateTime from)
	{
		if( step < 1 ) throw new IllegalArgumentException("The step must not be less than 1");
		
		final RRULE.Freq freq;
		final long interval;
		try
		{
			switch(unit)
			{
				case NANOS:
				case MICROS:
				case MILLIS:
				case SECONDS:
					Duration d = unit.getDuration().multipliedBy(step);
					if( d.getNano() != 0 ) throw new IllegalArgumentException("The step must be a whole number of seconds");
					freq = RRULE.Freq.SECONDLY; interval = d.getSeconds(); break;
				case MINUTES: freq = RRULE.Freq.MINUTELY; interval = step; break;
				case HOURS: freq = RRULE.Freq.HOURLY; interval = step; break;
				case HALF_DAYS: freq = RRULE.Freq.HOURLY; interval = Math.multiplyExact(step, 12); break;
				case DAYS: freq = RRULE.Freq.DAILY; interval = step; break;
				case WEEKS: freq = RRULE.Freq.WEEKLY; interval = step; break;
				case MONTHS: freq = RRULE.Freq.MONTHLY; interval = step; break;
				case YEARS: freq = RRULE.Freq.YEARLY; interval = step; break;
				case DECADES: freq = RRULE.Freq.YEARLY; interval = Math.multiplyExact(step, 10); break;
				case CENTURIES: freq = RRULE.Freq.YEARLY; interval = Math.multiplyExact(step, 100); break;
				case MILLENNIA: freq = RRULE.Freq.YEARLY; interval = Math.multiplyExact(step, 1000); break;
				default: throw new IllegalArgumentException("Unsupported time unit " + unit);
			}
		}
		catch(ArithmeticException e) { throw new IllegalArgumentException("The step is too large"); }
		if( interval > Integer.MAX_VALUE ) throw new IllegalArgumentException("The step is too large");
		final String rrule = "RRULE:FREQ=" + freq + ";INTERVAL=" + interval;
		
		Scheduler.Cron.Type c = new Scheduler.Cron() {}
			.template()
			.summary("Runs a task at regular interval")
			.description("This task runs every " + step + " " + StringUtils.toLowerCase(unit.toString()) + " starting from " + (from == null ? ZonedDateTime.now().withNano(0) : from))
			.create()
			.task(task)
			.start(from == null ? ZonedDateTime.now().withNano(0) : from)
			.rule(rrule);
		
		refresh();
		return c;
	}
	
	/**
	 * This method will re-inspect all {@link Cron} in the {@link Registry} to determine if
	 * some tasks need to run.
	 * You should call this method every time a Cron task is added in the Registry so that the scheduler
	 * recomputes the next action date.
	 */
	public abstract void refresh();
	
	/**
	 * RRULE parser and iterator, after the "RRULE" component of RFC-5545.
	 * <p>The series is anchored to DTSTART: period k starts at DTSTART plus k times INTERVAL units, and each period
	 * expands into its occurrences through the BYxxx parts (or the DTSTART fields they leave out). Only occurrences at
	 * or after DTSTART belong to the series; COUNT counts them from DTSTART and UNTIL is inclusive.</p>
	 * <p>Daily and longer periods are computed in local time in the DTSTART zone: a local time that does not exist
	 * (DST gap) is taken with the offset before the gap, and only on that day. Secondly, minutely and hourly periods
	 * are elapsed time.</p>
	 * <p>A day that does not exist in a month (the 31st, Feb 29, a BYMONTHDAY beyond the month length) clamps to the
	 * last day of that month instead of skipping the period, and a negative BYMONTHDAY counts from the end of the
	 * month. BYSECOND=60 is taken as 59.</p>
	 * <p>BYSETPOS, BYWEEKNO and BYYEARDAY are refused as unsupported. The series ends at the end of the year 9999,
	 * the last year a date of the RFC can name, or when the periods of 100 years in a row hold no occurrence: a rule
	 * that can never match ends instead of scanning the calendar.</p>
	 * @hidden
	 */
	@Internal
	public static class RRULE
	{
		private enum Freq { SECONDLY, MINUTELY, HOURLY, DAILY, WEEKLY, MONTHLY, YEARLY }
		
		private static final ZoneId UTC = ZoneId.of("UTC");
		private static final Pattern DATE = Pattern.compile("([0-9]{4})([0-9]{2})([0-9]{2})(?:[Tt]([0-9]{2})([0-9]{2})([0-9]{2})([Zz])?)?");
		private static final Pattern WEEKDAY = Pattern.compile("([+-]?[0-9]{1,2})?(SU|MO|TU|WE|TH|FR|SA)");
		private static final Map<String, DayOfWeek> WEEKDAYS = new HashMap<String, DayOfWeek>();
		static
		{
			WEEKDAYS.put("SU", DayOfWeek.SUNDAY);
			WEEKDAYS.put("MO", DayOfWeek.MONDAY);
			WEEKDAYS.put("TU", DayOfWeek.TUESDAY);
			WEEKDAYS.put("WE", DayOfWeek.WEDNESDAY);
			WEEKDAYS.put("TH", DayOfWeek.THURSDAY);
			WEEKDAYS.put("FR", DayOfWeek.FRIDAY);
			WEEKDAYS.put("SA", DayOfWeek.SATURDAY);
		}
		
		private final ZonedDateTime dtstart;
		private final Set<String> parts = new HashSet<String>();
		
		private Freq freq = null;
		private int interval = 1;
		private int count = -1;
		private ZonedDateTime until = null;
		private DayOfWeek wkst = DayOfWeek.MONDAY;
		private int[] bySecond = null;
		private int[] byMinute = null;
		private int[] byHour = null;
		private int[] byMonthDay = null;
		private int[] byMonth = null;
		/** each entry is { ordinal, day of week }, the ordinal being 0 for every such weekday */
		private List<int[]> byDay = null;
		/** the seconds of the day a secondly, minutely or hourly period may start at, null when the time of day is not limited */
		private int[] allowed = null;
		/** whether some allowed second of the day is reachable from a period starting at a second of the day, by residue modulo gcd(step, 86400) */
		private boolean[] reachable = null;
		
		/**
		 * Parses and checks a rule.
		 * <p>The rule is the "RRULE" line, with or without its "RRULE:" prefix, case-insensitive. It may come with a
		 * "DTSTART" line as in RFC-5545, before or after it and separated by a line break:
		 * {@code DTSTART;TZID=Europe/Brussels:20260105T090000} (or {@code DTSTART:20260105T090000Z} in UTC,
		 * {@code DTSTART:20260105T090000} in the zone of the specified start or else the system zone,
		 * {@code DTSTART;VALUE=DATE:20260105} at the start of that day). The start the rule gives is the start of the
		 * series, instead of the specified one. White space around the rule and around each line is ignored.</p>
		 * @param rrule the rule
		 * @param dtstart the start of the series when the rule gives none; it may be null to only check the rule, a
		 * local UNTIL is then read in UTC
		 * @throws IllegalArgumentException if the rule does not follow the grammar
		 * @throws UnsupportedOperationException if the rule is legal but uses an unsupported part
		 */
		public RRULE(final String rrule, final ZonedDateTime dtstart)
		{
			String rule = null;
			ZonedDateTime start = null;
			String[] lines = (rrule == null ? "" : rrule.strip()).split("\r?\n", -1);
			for( String raw : lines )
			{
				String line = raw.strip();
				if( line.isEmpty() && lines.length > 1 ) throw new IllegalArgumentException("A rule line must not be empty");
				if( line.regionMatches(true, 0, "DTSTART", 0, 7) && line.length() > 7 && (line.charAt(7) == ':' || line.charAt(7) == ';') )
				{
					if( start != null ) throw new IllegalArgumentException("DTSTART must not occur more than once");
					start = parseStart(line, dtstart == null ? ZoneId.systemDefault() : dtstart.getZone());
				}
				else
				{
					if( rule != null ) throw new IllegalArgumentException("A rule has a single RRULE line, and no other line than DTSTART");
					rule = line;
				}
			}
			if( start == null ) start = dtstart;
			
			this.dtstart = start == null ? null : start.withNano(0);
			String until = parse(rule == null ? "" : rule);
			
			if( freq == null ) throw new IllegalArgumentException("FREQ is required");
			if( parts.contains("COUNT") && parts.contains("UNTIL") ) throw new IllegalArgumentException("COUNT and UNTIL must not be used in conjunction");
			if( freq != Freq.YEARLY && parts.contains("BYWEEKNO") ) throw new IllegalArgumentException("BYWEEKNO is only valid when FREQ=YEARLY");
			if( (freq == Freq.DAILY || freq == Freq.WEEKLY || freq == Freq.MONTHLY) && parts.contains("BYYEARDAY") ) throw new IllegalArgumentException("BYYEARDAY is not valid when FREQ=" + freq);
			if( freq == Freq.WEEKLY && parts.contains("BYMONTHDAY") ) throw new IllegalArgumentException("BYMONTHDAY is not valid when FREQ=WEEKLY");
			if( freq != Freq.MONTHLY && freq != Freq.YEARLY && byDay != null && byDay.stream().anyMatch(d -> d[0] != 0) )
				throw new IllegalArgumentException("BYDAY with an ordinal is only valid when FREQ=MONTHLY or FREQ=YEARLY");
			if( parts.contains("BYSETPOS") && parts.stream().noneMatch(p -> p.startsWith("BY") && !p.equals("BYSETPOS")) )
				throw new IllegalArgumentException("BYSETPOS is only valid when another BYxxx part is set");
			
			if( until != null )
			{
				this.until = parseDate(until);
				// a date-only UNTIL is the whole day, inclusive
				Matcher m = DATE.matcher(until.substring(until.indexOf(':') + 1));
				if( m.matches() && m.group(4) == null )
					this.until = this.until.toLocalDate().plusDays(1).atStartOfDay(this.until.getZone()).minusNanos(1);
			}
			
			if( freq.compareTo(Freq.DAILY) < 0 ) limitTimeOfDay();
			
			// legal but unsupported
			if( parts.contains("BYSETPOS") ) throw new UnsupportedOperationException("BYSETPOS is not supported");
			if( parts.contains("BYWEEKNO") ) throw new UnsupportedOperationException("BYWEEKNO is not supported");
			if( parts.contains("BYYEARDAY") ) throw new UnsupportedOperationException("BYYEARDAY is not supported");
		}
		
		/**
		 * Computes the seconds of the day a secondly, minutely or hourly period may start at, when BYHOUR, or BYMINUTE
		 * (secondly and minutely), or BYSECOND (secondly) limit them
		 */
		private void limitTimeOfDay()
		{
			int[] seconds = freq == Freq.SECONDLY ? bySecond : null;
			int[] minutes = freq != Freq.HOURLY ? byMinute : null;
			if( byHour == null && minutes == null && seconds == null ) return;
			
			TreeSet<Integer> values = new TreeSet<Integer>();
			for( int hour = 0; hour < 24; hour++ )
				for( int minute = 0; minute < 60; minute++ )
					for( int second = 0; second < 60; second++ )
						if( (byHour == null || contains(byHour, hour)) && (minutes == null || contains(minutes, minute))
							&& (seconds == null || contains(seconds, second) || (second == 59 && contains(seconds, 60))) )
							values.add(hour * 3600 + minute * 60 + second);
			allowed = values.stream().mapToInt(Integer::intValue).toArray();
			
			int g = (int) gcd(step(), 86400);
			reachable = new boolean[g];
			for( int a : allowed ) reachable[a % g] = true;
		}
		
		private static long gcd(long a, long b)
		{
			while( b != 0 ) { long t = a % b; a = b; b = t; }
			return a;
		}
		
		/** the inverse of a modulo m, a and m being coprime */
		private static long inverse(long a, long m)
		{
			long t = 0, nt = 1, r = m, nr = a % m;
			while( nr != 0 )
			{
				long q = r / nr, x;
				x = t - q * nt; t = nt; nt = x;
				x = r - q * nr; r = nr; nr = x;
			}
			return Math.floorMod(t, m);
		}
		
		/**
		 * The index of the next secondly, minutely or hourly period, after the specified one, that may start at an
		 * allowed second of the day. The offset of the zone is assumed constant up to its next change: the search
		 * then never goes past that change, so that the shifted grid is searched again from there.
		 * @return the period index, or -1 if no period can ever start at an allowed second of the day
		 */
		private long nextAllowed(long period, ZonedDateTime start)
		{
			long step = step();
			long t = start.toLocalTime().toSecondOfDay();
			long g = reachable.length;
			long target = -1;
			if( reachable[(int) (t % g)] )
			{
				// t + j * step = a (mod 86400): j = (a - t) / g * inverse(step / g) (mod 86400 / g)
				long m = 86400 / g;
				long inv = inverse((step / g) % m, m);
				long best = Long.MAX_VALUE;
				for( int a : allowed )
				{
					if( Math.floorMod(a - t, g) != 0 ) continue;
					long j = Math.floorMod((a - t) / g * inv, m);
					if( j == 0 ) j = m;
					best = Math.min(best, j);
				}
				target = period + best;
			}
			
			ZoneOffsetTransition change = start.getZone().getRules().nextTransition(start.toInstant());
			if( change != null )
			{
				long seconds = Duration.between(dtstart.toInstant(), change.getInstant()).getSeconds();
				long after = Math.max(period + 1, (seconds + step - 1) / step);
				if( target < 0 || after < target ) target = after;
			}
			return target;
		}
		
		/**
		 * Reads the rule parts, and returns the raw UNTIL value (or null) to read once the whole rule is known
		 */
		private String parse(String source)
		{
			if( source.regionMatches(true, 0, "RRULE:", 0, 6) ) source = source.substring(6);
			if( source.isEmpty() ) return null;
			
			String until = null;
			for( String part : source.split(";", -1) )
			{
				if( part.isEmpty() ) throw new IllegalArgumentException("A rule part must not be empty");
				int eq = part.indexOf('=');
				if( eq <= 0 ) throw new IllegalArgumentException("Invalid rule part " + part);
				String name = part.substring(0, eq).toUpperCase(Locale.ROOT);
				String value = part.substring(eq + 1);
				if( value.isEmpty() ) throw new IllegalArgumentException(name + " value must not be empty");
				if( !parts.add(name) ) throw new IllegalArgumentException(name + " must not occur more than once");
				
				switch(name)
				{
					case "FREQ":
						try { freq = Freq.valueOf(value.toUpperCase(Locale.ROOT)); }
						catch(IllegalArgumentException e) { throw new IllegalArgumentException("Invalid FREQ " + value); }
						break;
					case "INTERVAL":
						interval = integer(name, value);
						if( interval < 1 ) throw new IllegalArgumentException("INTERVAL must not be less than 1");
						break;
					case "COUNT": count = integer(name, value); break;
					case "UNTIL": until = value; break;
					case "BYSECOND": bySecond = numbers(name, value, 0, 60, false); break;
					case "BYMINUTE": byMinute = numbers(name, value, 0, 59, false); break;
					case "BYHOUR": byHour = numbers(name, value, 0, 23, false); break;
					case "BYMONTHDAY": byMonthDay = numbers(name, value, 1, 31, true); break;
					case "BYMONTH": byMonth = numbers(name, value, 1, 12, false); break;
					case "BYYEARDAY": numbers(name, value, 1, 366, true); break;
					case "BYWEEKNO": numbers(name, value, 1, 53, true); break;
					case "BYSETPOS": numbers(name, value, 1, 366, true); break;
					case "BYDAY":
						byDay = new ArrayList<int[]>();
						for( String one : value.toUpperCase(Locale.ROOT).split(",", -1) )
						{
							Matcher m = WEEKDAY.matcher(one);
							if( !m.matches() ) throw new IllegalArgumentException("Invalid BYDAY value " + one);
							int ordinal = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
							if( m.group(1) != null && (ordinal == 0 || Math.abs(ordinal) > 53) ) throw new IllegalArgumentException("Invalid BYDAY value " + one);
							byDay.add(new int[] { ordinal, WEEKDAYS.get(m.group(2)).getValue() });
						}
						break;
					case "WKST":
						wkst = WEEKDAYS.get(value.toUpperCase(Locale.ROOT));
						if( wkst == null ) throw new IllegalArgumentException("Invalid WKST " + value);
						break;
					default: throw new IllegalArgumentException("Unknown rule part " + name);
				}
			}
			return until;
		}
		
		private static int integer(String name, String value)
		{
			if( !value.matches("[0-9]{1,10}") || Long.parseLong(value) > Integer.MAX_VALUE ) throw new IllegalArgumentException(name + " must be a non-negative integer");
			return Integer.parseInt(value);
		}
		
		/**
		 * Reads a list of numbers in [min, max], or in [-max, -min] as well when signed, sorted without duplicates
		 */
		private static int[] numbers(String name, String value, int min, int max, boolean signed)
		{
			TreeSet<Integer> values = new TreeSet<Integer>();
			for( String one : value.split(",", -1) )
			{
				if( !one.matches(signed ? "[+-]?[0-9]{1,3}" : "[0-9]{1,3}") ) throw new IllegalArgumentException("Invalid " + name + " value " + one);
				int v = Integer.parseInt(one);
				if( Math.abs(v) < min || Math.abs(v) > max ) throw new IllegalArgumentException("Invalid " + name + " value " + one);
				values.add(v);
			}
			return values.stream().mapToInt(Integer::intValue).toArray();
		}
		
		/**
		 * Reads a date or date-time value: "YYYYMMDD", "YYYYMMDDTHHMMSS" or "YYYYMMDDTHHMMSSZ", optionally prefixed
		 * by "TZID=zone:". A value without a zone is read in the DTSTART zone (UTC when there is none), a value
		 * ending with Z in UTC.
		 * @param date the value
		 * @return the date at the start of the day, or the date-time
		 * @throws IllegalArgumentException if the value is malformed or is not a valid date
		 */
		public ZonedDateTime parseDate(String date)
		{
			return parseDate(date, dtstart == null ? UTC : dtstart.getZone());
		}
		
		/**
		 * Reads a date or date-time value, a value without a zone being read in the specified zone
		 */
		private static ZonedDateTime parseDate(String date, ZoneId local)
		{
			ZoneId zone = local;
			String value = date;
			boolean tzid = value.regionMatches(true, 0, "TZID=", 0, 5);
			if( tzid )
			{
				// a zone id may hold a colon (GMT+01:00), a date value never does
				int colon = value.lastIndexOf(':');
				if( colon < 0 ) throw new IllegalArgumentException("Invalid date " + date);
				try { zone = ZoneId.of(value.substring(5, colon)); }
				catch(DateTimeException e) { throw new IllegalArgumentException("Invalid time zone in date " + date); }
				value = value.substring(colon + 1);
			}
			
			Matcher m = DATE.matcher(value);
			if( !m.matches() || (tzid && m.group(7) != null) ) throw new IllegalArgumentException("Invalid date " + date);
			if( m.group(7) != null ) zone = UTC;
			
			try
			{
				LocalDate day = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
				LocalTime time = m.group(4) == null ? LocalTime.MIDNIGHT 
					: LocalTime.of(Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
				return ZonedDateTime.of(day, time, zone);
			}
			catch(DateTimeException e) { throw new IllegalArgumentException("Invalid date " + date); }
		}
		
		/**
		 * Reads a "DTSTART[;TZID=zone][;VALUE=DATE|DATE-TIME]:value" line, a value without a zone being read in the
		 * specified zone
		 */
		private static ZonedDateTime parseStart(String line, ZoneId local)
		{
			// a zone id may hold a colon (GMT+01:00), a date value never does
			int colon = line.lastIndexOf(':');
			// the parameters follow the name after ';', a ':' right after the name starts the value
			if( colon < 7 || (line.charAt(7) == ':' && colon != 7) ) throw new IllegalArgumentException("Invalid DTSTART " + line);
			String value = line.substring(colon + 1);
			String head = line.substring(7, colon);
			String zone = null;
			Boolean date = null;
			for( String parameter : head.isEmpty() ? new String[0] : head.substring(1).split(";", -1) )
			{
				int eq = parameter.indexOf('=');
				String name = eq < 0 ? parameter : parameter.substring(0, eq).toUpperCase(Locale.ROOT);
				String v = eq < 0 ? "" : parameter.substring(eq + 1);
				if( name.equals("TZID") && zone == null && !v.isEmpty() ) zone = v;
				else if( name.equals("VALUE") && date == null && v.equalsIgnoreCase("DATE") ) date = true;
				else if( name.equals("VALUE") && date == null && v.equalsIgnoreCase("DATE-TIME") ) date = false;
				else throw new IllegalArgumentException("Invalid DTSTART parameter " + parameter);
			}
			if( date != null && date != (value.length() == 8) ) throw new IllegalArgumentException("Invalid DTSTART " + line);
			return parseDate(zone == null ? value : "TZID=" + zone + ":" + value, local);
		}
		
		/**
		 * Returns the start of the series: the DTSTART the rule gives, or else the one it was built with
		 * @return the start of the series, or null if there is none
		 */
		public ZonedDateTime start() { return dtstart; }
		
		/**
		 * Iterates the occurrences of the series, starting with the first one at or after the specified time.
		 * <p>{@link Iterator#next()} returns null once the series is exhausted.</p>
		 * @param from the time to start from, null for DTSTART
		 * @return the occurrences iterator
		 * @throws IllegalStateException if the rule has no DTSTART
		 */
		public Iterator<ZonedDateTime> iterator(ZonedDateTime from)
		{
			if( dtstart == null ) throw new IllegalStateException("DTSTART is required to iterate");
			final ZonedDateTime origin = from == null ? dtstart : from.withZoneSameInstant(dtstart.getZone());
			
			return new Iterator<ZonedDateTime>()
			{
				// COUNT numbers the occurrences from DTSTART, so the periods before 'from' still count
				private long period = count >= 0 ? 0 : firstPeriod(origin);
				private final Deque<ZonedDateTime> pending = new ArrayDeque<ZonedDateTime>();
				private int produced = 0;
				private boolean done = false;
				private ZonedDateTime next = null;
				
				public boolean hasNext()
				{
					while( next == null && !done )
					{
						if( pending.isEmpty() )
						{
							period = expand(period, pending);
							if( period < 0 ) { done = true; break; }
							continue;
						}
						
						ZonedDateTime candidate = pending.poll();
						if( (count >= 0 && produced >= count) || (until != null && candidate.isAfter(until)) ) { done = true; break; }
						produced++;
						if( !candidate.isBefore(origin) ) next = candidate;
					}
					return next != null;
				}
				
				public ZonedDateTime next()
				{
					if( !hasNext() ) return null;
					ZonedDateTime n = next;
					next = null;
					return n;
				}
			};
		}
		
		/**
		 * The index of a period that starts no later than the first period holding an occurrence at or after the time
		 */
		private long firstPeriod(ZonedDateTime time)
		{
			long elapsed;
			switch(freq)
			{
				case SECONDLY:
				case MINUTELY:
				case HOURLY: elapsed = Duration.between(dtstart, time).getSeconds() / step(); break;
				case DAILY: elapsed = ChronoUnit.DAYS.between(dtstart.toLocalDate(), time.toLocalDate()); break;
				case WEEKLY: elapsed = ChronoUnit.WEEKS.between(weekStart(dtstart.toLocalDate()), weekStart(time.toLocalDate())); break;
				case MONTHLY: elapsed = ChronoUnit.MONTHS.between(YearMonth.from(dtstart), YearMonth.from(time)); break;
				default: elapsed = time.getYear() - dtstart.getYear(); break;
			}
			if( freq.compareTo(Freq.DAILY) >= 0 ) elapsed /= interval;
			// one period earlier: the occurrences of a period may start before the period itself
			return Math.max(0, elapsed - 1);
		}
		
		/** the length of a secondly, minutely or hourly period in seconds */
		private long step()
		{
			return interval * (freq == Freq.SECONDLY ? 1L : freq == Freq.MINUTELY ? 60L : 3600L);
		}
		
		private LocalDate weekStart(LocalDate day)
		{
			return day.with(TemporalAdjusters.previousOrSame(wkst));
		}
		
		/**
		 * Adds to the queue the occurrences of the first period, from the specified one, that holds at least one
		 * occurrence at or after DTSTART.
		 * @return the index of the period after it, or -1 once the series is past the year 9999 or the periods
		 * starting within 100 years of the specified one hold no occurrence
		 */
		private long expand(long period, Deque<ZonedDateTime> queue)
		{
			TreeSet<ZonedDateTime> found = new TreeSet<ZonedDateTime>();
			// not armed on the first period, which DTSTART may leave empty although the rule matches
			ZonedDateTime horizon = null;
			while( found.isEmpty() )
			{
				if( freq.compareTo(Freq.DAILY) < 0 )
				{
					ZonedDateTime start = dtstart.plusSeconds(period * step());
					if( start.getYear() > 9999 ) return -1;
					if( horizon == null ) { if( period > 0 ) horizon = start.plusYears(100); }
					else if( start.isAfter(horizon) ) return -1;
					
					// skip the periods of a day that the limiting parts exclude, then those starting at an excluded time of day
					if( !dayMatches(start.toLocalDate()) )
					{
						long seconds = Duration.between(dtstart, start.toLocalDate().plusDays(1).atStartOfDay(start.getZone())).getSeconds();
						period = Math.max(period + 1, (seconds + step() - 1) / step());
						continue;
					}
					if( allowed != null && !contains(allowed, start.toLocalTime().toSecondOfDay()) )
					{
						period = nextAllowed(period, start);
						if( period < 0 ) return -1;
						continue;
					}
					
					for( int minute : freq == Freq.HOURLY && byMinute != null ? byMinute : new int[] { start.getMinute() } )
						for( int second : freq != Freq.SECONDLY && bySecond != null ? bySecond : new int[] { start.getSecond() } )
							found.add(start.withMinute(minute).withSecond(Math.min(second, 59)));
				}
				else
				{
					LocalDate start = periodStart(period);
					if( start == null ) return -1;
					if( horizon == null ) { if( period > 0 ) horizon = start.plusYears(100).atStartOfDay(dtstart.getZone()); }
					else if( start.atStartOfDay(dtstart.getZone()).isAfter(horizon) ) return -1;
					
					for( LocalDate day : days(start) )
						for( LocalTime time : times() )
						{
							// in a DST overlap, the earlier offset, except for DTSTART itself
							LocalDateTime local = LocalDateTime.of(day, time);
							found.add(local.equals(dtstart.toLocalDateTime()) ? dtstart : ZonedDateTime.of(local, dtstart.getZone()));
						}
				}
				
				period++;
				found.removeIf(t -> t.isBefore(dtstart));
			}
			queue.addAll(found);
			return period;
		}
		
		/**
		 * The first day of a daily or longer period, or null once the period is past the year 9999
		 */
		private LocalDate periodStart(long period)
		{
			LocalDate first = dtstart.toLocalDate();
			LocalDate start;
			switch(freq)
			{
				case DAILY: start = first.plusDays(period * interval); break;
				case WEEKLY: start = weekStart(first).plusWeeks(period * interval); break;
				case MONTHLY: start = YearMonth.from(first).plusMonths(period * interval).atDay(1); break;
				default:
					// checked before it is built: a long interval goes past the range of a date
					long year = first.getYear() + period * interval;
					if( year > 9999 ) return null;
					start = LocalDate.of((int) year, 1, 1);
					break;
			}
			return start.getYear() > 9999 ? null : start;
		}
		
		/**
		 * The days of a daily or longer period
		 * @param start the first day of the period
		 */
		private List<LocalDate> days(LocalDate start)
		{
			LocalDate first = dtstart.toLocalDate();
			List<LocalDate> days = new ArrayList<LocalDate>();
			switch(freq)
			{
				case DAILY:
					if( dayMatches(start) ) days.add(start);
					break;
				case WEEKLY:
					for( int i = 0; i < 7; i++ )
					{
						LocalDate d = start.plusDays(i);
						boolean weekday = byDay == null ? d.getDayOfWeek() == first.getDayOfWeek() : byDay.stream().anyMatch(w -> w[1] == d.getDayOfWeek().getValue());
						if( weekday && (byMonth == null || contains(byMonth, d.getMonthValue())) ) days.add(d);
					}
					break;
				case MONTHLY:
					YearMonth month = YearMonth.from(start);
					if( byMonth == null || contains(byMonth, month.getMonthValue()) ) days.addAll(monthDays(month, null));
					break;
				default:
					int year = start.getYear();
					if( byMonth == null && byDay != null )
					{
						// the BYDAY ordinals count within the year
						List<LocalDate> weekdays = weekdays(allDays(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)));
						if( byMonthDay == null ) days.addAll(weekdays);
						else for( int m = 1; m <= 12; m++ ) days.addAll(monthDays(YearMonth.of(year, m), weekdays));
					}
					else if( byMonth == null && byMonthDay == null ) days.addAll(monthDays(YearMonth.of(year, first.getMonthValue()), null));
					else for( int m : byMonth != null ? byMonth : new int[] { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12 } ) days.addAll(monthDays(YearMonth.of(year, m), null));
					break;
			}
			return days;
		}
		
		/**
		 * The days of a month the rule selects, sorted
		 * @param month the month
		 * @param weekdays the BYDAY days already computed for a wider scope, or null to compute them within the month
		 */
		private List<LocalDate> monthDays(YearMonth month, List<LocalDate> weekdays)
		{
			TreeSet<LocalDate> days = new TreeSet<LocalDate>();
			if( byMonthDay != null )
			{
				for( int d : byMonthDay ) days.add(month.atDay(clamp(d, month.lengthOfMonth())));
				if( byDay != null ) days.retainAll(weekdays != null ? weekdays : weekdays(allDays(month.atDay(1), month.atEndOfMonth())));
			}
			else if( byDay != null ) days.addAll(weekdays(allDays(month.atDay(1), month.atEndOfMonth())));
			else days.add(month.atDay(Math.min(dtstart.getDayOfMonth(), month.lengthOfMonth())));
			return new ArrayList<LocalDate>(days);
		}
		
		/** the days from first to last, inclusive */
		private static List<LocalDate> allDays(LocalDate first, LocalDate last)
		{
			List<LocalDate> all = new ArrayList<LocalDate>();
			for( LocalDate d = first; !d.isAfter(last); d = d.plusDays(1) ) all.add(d);
			return all;
		}
		
		/**
		 * The days of the scope that match BYDAY: every such weekday, or the nth one from the start (or the end
		 * when negative) of the scope
		 */
		private List<LocalDate> weekdays(List<LocalDate> scope)
		{
			TreeSet<LocalDate> days = new TreeSet<LocalDate>();
			for( int[] w : byDay )
			{
				List<LocalDate> matching = new ArrayList<LocalDate>();
				for( LocalDate d : scope ) if( d.getDayOfWeek().getValue() == w[1] ) matching.add(d);
				if( w[0] == 0 ) days.addAll(matching);
				else
				{
					int i = w[0] > 0 ? w[0] - 1 : matching.size() + w[0];
					if( i >= 0 && i < matching.size() ) days.add(matching.get(i));
				}
			}
			return new ArrayList<LocalDate>(days);
		}
		
		/**
		 * Whether a day passes the BYMONTH, BYMONTHDAY and BYDAY parts that limit a daily or shorter period
		 */
		private boolean dayMatches(LocalDate day)
		{
			if( byMonth != null && !contains(byMonth, day.getMonthValue()) ) return false;
			if( byMonthDay != null && Arrays.stream(byMonthDay).noneMatch(d -> clamp(d, day.lengthOfMonth()) == day.getDayOfMonth()) ) return false;
			if( byDay != null && byDay.stream().noneMatch(w -> w[1] == day.getDayOfWeek().getValue()) ) return false;
			return true;
		}
		
		/**
		 * The times of a day the rule selects, sorted
		 */
		private Set<LocalTime> times()
		{
			TreeSet<LocalTime> times = new TreeSet<LocalTime>();
			for( int hour : byHour != null ? byHour : new int[] { dtstart.getHour() } )
				for( int minute : byMinute != null ? byMinute : new int[] { dtstart.getMinute() } )
					for( int second : bySecond != null ? bySecond : new int[] { dtstart.getSecond() } )
						times.add(LocalTime.of(hour, minute, Math.min(second, 59)));
			return times;
		}
		
		/** a month day, negative from the end of the month, clamped to the month */
		private static int clamp(int day, int length)
		{
			return day > 0 ? Math.min(day, length) : Math.max(1, length + 1 + day);
		}
		
		private static boolean contains(int[] values, int value)
		{
			return Arrays.binarySearch(values, value) >= 0;
		}
	}
}
