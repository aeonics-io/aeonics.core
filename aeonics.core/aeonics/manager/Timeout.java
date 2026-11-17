package aeonics.manager;

import java.lang.ref.WeakReference;

import aeonics.util.Callback;

/**
 * This manager is keeping track of elements that expire or should be triggered after a specified amount of time.
 * An element can only be triggered once and then it is removed from the watch list.
 * In behavior, this is similar to {@link Scheduler#in(java.util.function.Consumer, long)} but the intent is not the same.
 */
public abstract class Timeout extends Manager.Type
{
	/**
	 * Hardcoded manager type
	 */
	public final Class<? extends Manager.Type> manager() { return Timeout.class; }
	
	/**
	 * Returns the current active instance of this manager type.
	 * @return the current active instance of this manager type
	 */
	public static Timeout get() { return Manager.of(Timeout.class); }
	
	/**
	 * This class englobes a target object to track and defines a {@link #delay()}.
	 * The target object is kept as a weak reference.
	 * 
	 * Once the delay is reached then the {@link #onExpire} callback will be triggered with the target.
	 * If the target was garbage collected, then the callback is never called and this tracker instance is subject to removal from the timeout watch list.
	 * 
	 * If the delay is <code>&lt; 0</code> then this tracker is considered cancelled and is subject to removal from the timeout watch list.
	 * @see #delay()
	 * @param <T> the type of target element
	 */
	public abstract static class Tracker<T>
	{
		/**
		 * Creates a target instance with the specified element.
		 * The target element may be null in which case it is the responsibility of the caller to perform the specified logic upon {@link #onExpire()}.
		 * @param target the target element
		 */
		protected Tracker(T target) { this.target = target == null ? null : new WeakReference<T>(target); }
		
		/**
		 * Creates a target instance with the specified element.
		 * The target element may be null in which case it is the responsibility of the caller to perform the specified logic upon {@link #onExpire()}.
		 * @param name the tracker name
		 * @param target the target element
		 */
		protected Tracker(String name, T target) { this.name = name; this.target = target == null ? null : new WeakReference<T>(target); }
		
		/**
		 * Creates a target instance with a null element.
		 * Since the element is null, it is the responsibility of the caller to perform the specified logic upon {@link #onExpire()}.
		 * @param name the tracker name
		 */
		protected Tracker(String name) { this.name = name; this.target = null; }
		
		private String name = null;
		
		/**
		 * Returns the tracker name
		 * @return the tracker name, defaults to null
		 */
		public String name() { return name; }
		
		/**
		 * Sets the tracker name
		 * @param value the name
		 * @return this for chaining
		 */
		public Tracker<T> name(String value) { this.name = value; return this; }
		
		/**
		 * Target element, null for a tracker created without one
		 */
		private WeakReference<T> target;
		/**
		 * Returns the target element or null if it was garbage collected meanwhile
		 * @return the target element
		 */
		public T target() { return target == null ? null : target.get(); }
		
		/**
		 * Returns whether the target was garbage collected: this tracker was created with a target element that is gone.
		 * A tracker created without a target never loses it, and its {@link #onExpire()} handlers are called on expiry.
		 * @return true if the target was lost
		 */
		public boolean lost() { return target != null && target.get() == null; }
		
		/**
		 * Returns the delay in milliseconds after which this element expires.
		 * This method may be called multiple times, pushing back the timeout value by the specified amount every time.
		 * <p>If the element has expired, this method <b>must return 0</b>. The {@link #onExpire()} handler will be called, then this tracker instance is subject to removal from the timeout watch list.</p>
		 * <p>If the returned delay is <b>negative</b>, it is considered cancelled and not expired, this tracker instance is then subject to removal from the timeout watch list without ever triggering the {@link #onExpire()} handler.</p>
		 * <p>If the value is <b>positive</b>, then it is not yet expired and will be checked again later.</p>
		 * @return the delay in milliseconds
		 */
		public abstract long delay();
		
		/**
		 * The onExpire callback
		 */
		private Callback<T, Tracker<T>> onExpire = new Callback<>(this);
		/**
		 * Gets the callback object that will be called when the element has expired.
		 * @see #delay()
		 * @return the onExpire callback
		 */
		public Callback<T, Tracker<T>> onExpire() { return onExpire; }
	}
	
	/**
	 * Adds the specified tracker to the watch list.
	 * @param <T> the tracked element type
	 * @param tracker the tracker
	 */
	public abstract <T> void watch(Tracker<T> tracker);
	
	/**
	 * Removes the specified tracker from the watch list.
	 * @param <T> the tracked element type
	 * @param tracker the tracker
	 */
	public abstract <T> void remove(Tracker<T> tracker);
	
	/**
	 * This method will re-inspect all {@link Tracker} in the watch list to determine if
	 * some elements have expired.
	 * You should not need to call this method unless in some specific circumstances.
	 * <p>A refresh is an occasional forced check, not meant for concurrent or frequent calls: a refresh that comes while
	 * the trackers are being inspected may be missed, and the check then happens at the next expiry or refresh.</p>
	 */
	public abstract void refresh();
}
