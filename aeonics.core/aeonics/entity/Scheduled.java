package aeonics.entity;

import java.time.ZonedDateTime;
import java.util.function.Supplier;

import aeonics.entity.Step.Origin;
import aeonics.manager.Lifecycle;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.manager.Scheduler;
import aeonics.manager.Scheduler.Cron;
import aeonics.manager.Scheduler.Task;
import aeonics.manager.Snapshot;
import aeonics.template.Parameter;
import aeonics.util.Functions.Consumer;

/**
 * This class represents an origin step that is activated at regular interval.
 * <p>You should provide the {@link Scheduled.Type#task(Consumer)} and set a recurrence rule.</p>
 */
public class Scheduled extends Origin
{
	public static class Type extends Origin.Type
	{
		public Type()
		{
			super();
			snapshotMode(SnapshotMode.UPDATE);
		}
		
		private Consumer<ZonedDateTime> task = null;
		private Scheduler.Cron.Type cron = null;
		
		@Override
		public void produce(Message message, String output)
		{
			super.produce(message, output);
		}
		
		@Override
		public <T extends Entity> T name(String value)
		{
			if( cron != null && cron.task() instanceof Task )
				((Task)cron.task()).name(value);
			return super.name(value);
		}
		
		private void runTask(ZonedDateTime value)
		{
			if( task != null )
			{
				try
				{
					task.accept(value);
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).warning(Scheduled.class, e);
				}
			}
		}
		
		/**
		 * Sets the task that shall run at the specified interval
		 * @param value the current time
		 * @return this
		 */
		public Type task(Consumer<ZonedDateTime> value)
		{
			this.task = value;
			if( cron != null && value instanceof Task && cron.task() instanceof Task )
				((Task)cron.task()).name(((Task)value).name());
				
			return this;
		}
		
		@Override
		public void start()
		{
			if( cron != null )
			{
				// the scheduler unregisters a cron whose next occurrence cannot be computed, and clears its internal flag
				cron.internal(true);
				if( !Registry.of(Scheduler.Cron.class).contains(cron.id()) )
					Registry.add(cron);
				Manager.of(Scheduler.class).refresh();
				started(true);
			}
		}
		
		@Override
		public void stop()
		{
			if( cron != null )
			{
				withdraw();
				stopped(true);
			}
		}
		
		/**
		 * Adds a DTSTART line for the current time to the rule parameter when it has none, and returns the rule: the
		 * parameter alone then holds the whole series, which a restore brings back unchanged
		 */
		private String anchor()
		{
			String rule = valueOf("rule").asString();
			String anchored = Cron.anchor(rule, ZonedDateTime.now().withNano(0));
			if( anchored != null && !anchored.equals(rule) ) parameter("rule", anchored);
			return anchored;
		}
		
		/**
		 * Removes the cron from the registry, so that it no longer runs until the next start
		 */
		private void withdraw()
		{
			// the registry only removes an entity that is not internal
			cron.internal(false);
			Registry.of(Scheduler.Cron.class).remove(cron);
			cron.internal(true);
		}
	}
	
	protected Class<? extends Scheduled.Type> defaultTarget() { return Scheduled.Type.class; }
	protected Supplier<? extends Scheduled.Type> defaultCreator() { return Scheduled.Type::new; }
	
	@Override
	public Origin.Template template()
	{
		return super.template()
			.icon("alarm")
			.summary("Scheduled origin")
			.description("This data origin is triggered automatically at regular interval.")
			.add(new Parameter("rule")
				.summary("Recurring rule")
				.description("The recurrence is defined by an RFC-5545 RRULE, optionally preceded by a DTSTART line on its own line. "
					+ "A rule given without a DTSTART starts when it is set: the DTSTART line is then added to it. "
					+ "A rule that is not a valid RRULE is refused, and a blank rule means no schedule.")
				.format(Parameter.Format.TEXT)
				// a rule that throws is a refused value
				.rule((rule) -> { Cron.check(rule); return true; }))
			.onCreate((data, instance) -> 
			{
				((Scheduled.Type)instance).cron = new Cron() { }
					.template()
					.create()
					.task(Task.of(instance.name(), (time) -> { ((Scheduled.Type)instance).runTask(time); }));
				// the cron is registered when the origin starts, not at its creation
				((Scheduled.Type)instance).withdraw();
				// the template refuses an invalid rule before this runs: what can still fail here (parameter validation
				// turned off) is logged, and the origin still starts with no schedule until a valid rule is set
				try { ((Scheduled.Type)instance).cron.rule(((Scheduled.Type)instance).anchor()); }
				catch(Exception e) { Manager.of(Logger.class).warning(Scheduled.class, e); }
					
				if( Manager.of(Lifecycle.class).phase() == Lifecycle.Phase.RUN && !Snapshot.isRestoring() )
					((Scheduled.Type)instance).start();
			})
			.onUpdate((data, instance) -> 
			{
				if( data.get("parameters").containsKey("rule") )
				{
					((Scheduled.Type)instance).cron.rule(((Scheduled.Type)instance).anchor());
					// a started origin registers its cron again, in case the scheduler unregistered it
					if( Manager.of(Lifecycle.class).phase() == Lifecycle.Phase.RUN && ((Scheduled.Type)instance).started() )
						((Scheduled.Type)instance).start();
				}
			});
	}
}
