package aeonics.manager;

import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;

import aeonics.data.Data;
import aeonics.manager.Executor.Task;
import aeonics.util.Callback;
import aeonics.util.Functions.BiConsumer;
import aeonics.util.Functions.Consumer;

/**
 * Manages restore points of the system.
 * This manager is responsible to create snapshots and to restore them.
 * Entities or Plugins that want to react to such events may add a callback handler to be notified when such events happen.
 */
public abstract class Snapshot extends Manager.Type
{
	/**
	 * This class is used to track the owning module of the handler.
	 * This can then be used by the Snapshot implementation to discriminate the process.
	 */
	protected static class ModuleAwareBiConsumer implements BiConsumer<Data, Snapshot>
	{
		private Consumer<Data> handler = null;
		
		/**
		 * Private constructor to wrap the handler
		 * @param handler the original handler
		 */
		private ModuleAwareBiConsumer(Consumer<Data> handler) { this.handler = handler; }
		
		/**
		 * Returns the class definition of the original handler
		 * @return the class definition of the original handler
		 */
		public Class<?> origin() { return handler == null ? null : handler.getClass(); }

		public void accept(Data a, Snapshot b) throws Exception { if( handler != null ) handler.accept(a); }
	}
	
	/**
	 * Hardcoded manager type
	 */
	public final Class<? extends Manager.Type> manager() { return Snapshot.class; }
	
	/**
	 * Returns the current active instance of this manager type.
	 * @return the current active instance of this manager type
	 */
	public static Snapshot get() { return Manager.of(Snapshot.class); }
	
	/**
	 * The snapshot create callback
	 */
	protected static Callback<Data, Snapshot> createCallback = new Callback<>(() -> Manager.of(Snapshot.class));
	
	/**
	 * Adds an event handler to react to the current snapshot phase.
	 * Implementations may store elements in the provided data object that will be persisted at the end of the snapshot phase.
	 * For isolation purposes, a new empty data object will be provided per plugin (java module scope).
	 * @param handler the snapshot handler
	 */
	public static void onSnapshot(Consumer<Data> handler) { createCallback.then(new ModuleAwareBiConsumer(handler)); }
	
	/**
	 * The snapshot restore callback
	 */
	protected static Callback<Data, Snapshot> restoreCallback = new Callback<>(() -> Manager.of(Snapshot.class));
	
	/**
	 * Adds an event handler to react to the current restore phase.
	 * Implementations may fetch elements from the provided data object.
	 * For isolation purposes, each plugin (java module scope) will be given its own data object.
	 * @param handler the restore handler
	 */
	public static void onRestore(Consumer<Data> handler) { restoreCallback.then(new ModuleAwareBiConsumer(handler)); }
	
	/**
	 * The callback run before the restore handlers
	 */
	protected static Callback<String, Snapshot> beforeRestoreCallback = new Callback<>(() -> Manager.of(Snapshot.class));
	
	/**
	 * Adds an event handler that runs once before the restore handlers, when a restore starts.
	 * <p>This is where what must not run on a partially restored system is stopped: the origins (servers,
	 * schedules...) that receive or produce work.</p>
	 * @param handler the handler, given the name of the snapshot being restored
	 */
	public static void beforeRestore(Consumer<String> handler) { beforeRestoreCallback.then((name, snapshot) -> handler.accept(name)); }
	
	/**
	 * The callback run after the restore handlers
	 */
	protected static Callback<String, Snapshot> afterRestoreCallback = new Callback<>(() -> Manager.of(Snapshot.class));
	
	/**
	 * Adds an event handler that runs once after all the restore handlers, when the whole snapshot is restored, even
	 * when some restore handlers failed.
	 * <p>This is where what was stopped before the restore is started again.</p>
	 * @param handler the handler, given the name of the restored snapshot
	 */
	public static void afterRestore(Consumer<String> handler) { afterRestoreCallback.then((name, snapshot) -> handler.accept(name)); }
	
	/**
	 * Whether a restore is in progress, from the call to restore until the after restore handlers
	 */
	private final AtomicBoolean restoring = new AtomicBoolean(false);
	
	/**
	 * Returns whether a restore is in progress on this manager, from the call to restore until the after restore
	 * handlers.
	 * @return true while a restore is in progress
	 */
	public boolean restoring() { return restoring.get(); }
	
	/**
	 * Marks a restore as started, for the implementation that runs it. Only one restore runs at a time: another one is
	 * refused while one is in progress, never queued.
	 * @throws IllegalStateException if a restore is already in progress
	 */
	protected void beginRestore()
	{
		if( !restoring.compareAndSet(false, true) ) throw new IllegalStateException("A restore is already in progress");
	}
	
	/**
	 * Marks the restore in progress as finished, for the implementation that runs it.
	 */
	protected void endRestore() { restoring.set(false); }
	
	/**
	 * Returns whether a restore is in progress on the current snapshot manager. An origin created or updated during
	 * a restore is not started on its own: it is started once the whole snapshot is restored.
	 * @return true while a restore is in progress
	 */
	public static boolean isRestoring()
	{
		Snapshot snapshot = Manager.of(Snapshot.class);
		return snapshot != null && snapshot.restoring();
	}
	
	/**
	 * Creates a new snapshot using the specified suffix while the prefix is usually the date of the snapshot.
	 * 
	 * <p>Snapshots are always performed asynchronously and handlers are called sequentially.
	 * When all {@link #onSnapshot(Consumer)} handlers have executed, the returned task will complete with the final snapshot name.</p>
	 * 
	 * <p>A null suffix is an empty suffix. Two snapshots created with the same suffix in the same second have the same name:
	 * the second one overwrites the first.</p>
	 * 
	 * @param suffix the snapshot suffix (will be sanitized to contain 0 to 30 alpha numerical characters a-zA-Z0-9), null for none
	 * @return the asynchronous snapshot task
	 */
	public abstract Task<String> create(String suffix);
	
	/**
	 * Checks if the specified snapshot exists and triggers the restore operation.
	 * 
	 * <p>Snapshots are always performed asynchronously and handlers are called sequentially: the
	 * {@link #beforeRestore(Consumer)} handlers, the {@link #onRestore(Consumer)} handlers, then the
	 * {@link #afterRestore(Consumer)} handlers. When they have all executed, the returned task will complete.</p>
	 * 
	 * <p>The content of the snapshot is read before any handler runs: a snapshot the manager cannot or will not read
	 * (encrypted without the matching key, not encrypted while the manager encrypts, or not valid) is refused and nothing
	 * is restored.</p>
	 * 
	 * @param snapshot the snapshot name, exactly as listed by {@link #list()}
	 * @return the asynchronous restore task
	 * @throws IllegalArgumentException if the name is not an existing snapshot exactly as listed by {@link #list()}
	 * @throws IllegalStateException if the snapshot content cannot be read, or if another restore is in progress (a
	 * restore is never queued): nothing is restored
	 */
	public abstract Task<Void> restore(String snapshot);
	
	/**
	 * Uploads a plain snapshot in this system, as {@link #upload(byte[], String)} without a key.
	 * 
	 * @param snapshot the snapshot content
	 * @throws IllegalArgumentException if the snapshot is not compatible with this system
	 */
	public void upload(byte[] snapshot) { upload(snapshot, null); }
	
	/**
	 * Uploads a snapshot in this system, as produced by {@link #download(String, String)}.
	 * 
	 * <p>A snapshot encrypted for the transfer is decrypted with the given key. The whole content is read and checked
	 * before anything is stored, and it is then stored as this system stores its own snapshots: encrypted with the
	 * snapshot key of this system, which the uploader does not need to know, or in plain text without one.</p>
	 * 
	 * @param snapshot the snapshot content
	 * @param key the key the snapshot was encrypted with for the transfer, or null (or blank) for a plain snapshot
	 * @throws IllegalArgumentException if the snapshot is not compatible with this system, or cannot be decrypted with
	 * the given key: nothing is stored
	 */
	public abstract void upload(byte[] snapshot, String key);
	
	/**
	 * Downloads a plain snapshot, as {@link #download(String, String)} without a key.
	 * 
	 * @param snapshot the snapshot name, exactly as listed by {@link #list()}
	 * @return the snapshot content
	 * @throws IllegalArgumentException if the name is not an existing snapshot exactly as listed by {@link #list()}
	 */
	public byte[] download(String snapshot) { return download(snapshot, null); }
	
	/**
	 * Downloads a snapshot, encrypted for the transfer with the given key, or in plain text without one.
	 * 
	 * <p>The snapshot is read with the snapshot key of this system and written again for the transfer, so the
	 * downloader never needs to know the key of this system, and the download can be uploaded on any system with the
	 * same transfer key.</p>
	 * 
	 * @param snapshot the snapshot name, exactly as listed by {@link #list()}
	 * @param key the key to encrypt the download with, or null (or blank) for a plain download
	 * @return the snapshot content
	 * @throws IllegalArgumentException if the name is not an existing snapshot exactly as listed by {@link #list()}
	 * @throws IllegalStateException if the stored snapshot cannot be read
	 */
	public abstract byte[] download(String snapshot, String key);
	
	/**
	 * Lists all available snapshots
	 * @return the list of snapshots
	 */
	public abstract Collection<String> list();
	
	/**
	 * Permanently removes a snapshot
	 * @param snapshot the snapshot to remove, exactly as listed by {@link #list()}
	 * @throws IllegalArgumentException if the name is not an existing snapshot, nothing is removed then
	 */
	public abstract void remove(String snapshot);
	
	/**
	 * Permanently removes every snapshot, and anything else the snapshot store holds.
	 * Without a snapshot store, there is nothing to remove.
	 */
	public abstract void clear();
	
	/**
	 * Checks if a snapshot exists
	 * @param snapshot the snapshot to check, exactly as listed by {@link #list()}
	 * @return true if the name is exactly a listed snapshot, false otherwise
	 */
	public abstract boolean exists(String snapshot);
	
	/**
	 * Gets the name of the latest snapshot or <code>null</code> if there are no snapshots.
	 * @return the the latest snapshot name
	 */
	public abstract String latest();
}
