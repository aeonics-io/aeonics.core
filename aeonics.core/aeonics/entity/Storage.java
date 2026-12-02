package aeonics.entity;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.JDBCType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import aeonics.data.Data;
import aeonics.manager.Config;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Relationship;
import aeonics.template.Template;
import aeonics.util.Functions.BiConsumer;
import aeonics.util.Json;
import aeonics.util.StringUtils;

/**
 * The Storage entity can be used to persist some content using a typical directory structure.
 * The storage persistency may be temporary or long-lived, local or remote, file-based or any other implementation.
 * 
 * <p>The basic {@link Type#put(String, byte[])} and {@link Type#get(String)} focus only on the content itself, not any metadata.
 * If some metadata is necessary (file attributes or else) it is recommended to wrap the content and the matadata in a {@link Data}
 * structure instead.</p>
 * 
 * <p>The storage paths are <b>case sensitive</b> and use a <b>forward slash</b> separator <code>"/"</code> for path traversal.</p>
 * 
 * <p>Within a storage, absolute or relative paths are treated equally, this means that the path <code>"foo/bar"</code> or <code>"/foo/bar"</code> 
 * are considered equal. Implementations should always normalize the path and eventually resolve or relativize if needed.</p>
 * 
 * @see Storage#normalize(String)
 * @see Storage#resolve(String, String)
 * @see Storage#relativize(String, String)
 */
public abstract class Storage extends Item<Storage.Type>
{
	/**
	 * Normalizes the provided path.
	 * <ul>
	 * <li>leading and trailing '/' are removed</li>
	 * <li>contiguous '/' are flattened as one</li>
	 * <li>current directory '.' are removed</li>
	 * <li>parent directory '..' are honored</li>
	 * <li>backslashes '\\' are converted to '/'</li>
	 * <li>blank or null is converted to ""</li>
	 * </ul>
	 * <p>A path holding a character that is not printable text is refused rather than repaired: a control character
	 * (C0, DEL and C1), a format character (invisible formatting such as zero width or direction marks), a line or
	 * paragraph separator, a surrogate that is not part of a pair, or a noncharacter (U+FDD0 to U+FDEF and the last
	 * two code points of every plane). The normalized path never contains an empty, '.' or '..' segment.
	 * A '..' that would climb above the root has nothing to remove and is dropped.</p>
	 * @param path the requested path
	 * @return the normalized path
	 * @throws IllegalArgumentException if the path holds a character that is not printable text
	 */
	public static String normalize(String path)
	{
		if( path == null ) return "";
		
		if( path.codePoints().anyMatch(Storage::invalid) )
			throw new IllegalArgumentException("Invalid path: control, format, separator, unpaired surrogate and noncharacters are not allowed");
		String cleaned = path.replace('\\', '/');
		if( cleaned.isBlank() ) return "";
		
		String[] parts = StringUtils.split(cleaned, "/");
		LinkedList<String> stack = new LinkedList<>();
		for( String p : parts )
		{
			if( p.isEmpty() || p.equals(".") ) { continue; }
			if( p.equals("..") ) { if( stack.size() > 0 ) stack.removeLast(); continue; }
			stack.add(p);
		}
		
		StringJoiner j = new StringJoiner("/");
		for( String p : stack )
			j.add(p);
		return j.toString();
	}
	
	/**
	 * Tells whether a code point is refused in a path
	 * @param c the code point, an unpaired surrogate being given as itself
	 * @return true if the code point is not printable text
	 */
	private static boolean invalid(int c)
	{
		int type = Character.getType(c);
		return Character.isISOControl(c)
			|| type == Character.FORMAT
			|| type == Character.SURROGATE
			|| type == Character.LINE_SEPARATOR
			|| type == Character.PARAGRAPH_SEPARATOR
			|| (c >= 0xFDD0 && c <= 0xFDEF)
			|| (c & 0xFFFE) == 0xFFFE;
	}
	
	/**
	 * Resolves the provided path against a root path
	 * @param root the root path to resolve against (will not be normalized)
	 * @param path the requested path (will be normalized)
	 * @return the resolved path
	 * @throws IllegalArgumentException if the path holds a character that is not printable text
	 */
	public static String resolve(String root, String path)
	{
		return root + "/" + normalize(path);
	}
	
	/**
	 * Relativizes the provided path against a root path.
	 * The root is only stripped when the path is the root itself or is under it on a segment boundary:
	 * the root <code>"a"</code> applies to <code>"a/b"</code> but not to <code>"ab"</code>.
	 * @param root the root path to relativize against
	 * @param path the requested path
	 * @return the normalized relativized path, or the normalized path if it is not under the root
	 */
	public static String relativize(String root, String path)
	{
		String r = normalize(root);
		String p = normalize(path);
		if( r.isEmpty() ) return p;
		if( p.equals(r) ) return "";
		if( p.startsWith(r + "/") ) return p.substring(r.length() + 1);
		return p;
	}
	
	/**
	 * Returns whether or not the normalized path is the normalized directory itself or is under it on a segment boundary.
	 * The empty directory is the root and contains every path.
	 * @param directory the normalized directory
	 * @param path the normalized path
	 * @return true if the path is the directory or is under it
	 */
	private static boolean within(String directory, String path)
	{
		return directory.isEmpty() || path.equals(directory) || path.startsWith(directory + "/");
	}
	
	/**
	 * Superclass for all storage entities.
	 */
	public abstract static class Type extends Entity
	{
		/**
		 * Store some content using the specified path name.
		 * Null content stores an empty entry, created or overwritten.
		 * By default, this method calls {@link #put(String, String)} with the <code>toString()</code> representation of the content.
		 * @param path the full path
		 * @param content the content to store
		 * @throws IllegalArgumentException if the content or the path are incorrect or cannot be honored
		 * @throws RuntimeException if a technical error happens
		 */
		public void put(String path, Data content) { put(path, content == null ? (String) null : content.toString()); }
		
		/**
		 * Store some content using the specified path name.
		 * Null content stores an empty entry, created or overwritten.
		 * By default, this method calls {@link #put(String, byte[])} with the <code>getBytes(StandardCharsets.UTF_8)</code> representation of the content.
		 * @param path the full path
		 * @param content the content to store
		 * @throws IllegalArgumentException if the content or the path are incorrect or cannot be honored
		 * @throws RuntimeException if a technical error happens
		 */
		public void put(String path, String content) { put(path, content == null ? (byte[]) null : content.getBytes(StandardCharsets.UTF_8)); }
		
		/**
		 * Store some content using the specified path name.
		 * A null path stores nothing and is silently ignored, like a null path in {@link #remove(String)}.
		 * Null content stores an empty entry, created or overwritten (like <code>touch</code>, useful as a flag);
		 * this holds for every overload.
		 * A path that normalizes to the root (<code>""</code>, <code>"/"</code>, <code>".."</code>, ...) names no entry and is incorrect.
		 * @param path the full path
		 * @param content the content to store
		 * @throws IllegalArgumentException if the content or the path are incorrect or cannot be honored
		 * @throws RuntimeException if a technical error happens
		 */
		public abstract void put(String path, byte[] content);
		
		/**
		 * Retrieve the content of the specified final entry
		 * @param path the full path
		 * @return the content or null if not found
		 */
		public abstract byte[] get(String path);
		
		/**
		 * Retrieve the content of the specified final entry as an UTF-8 String
		 * @param path the full path
		 * @return the content or null if not found
		 */
		public String getString(String path) { byte[] b = get(path); return b == null ? null : new String(b, StandardCharsets.UTF_8); }
		
		/**
		 * Retrieve the content of the specified final entry parsed from JSON
		 * @param path the full path
		 * @return the content or null if not found
		 */
		public Data getData(String path) { String s = getString(path); return s == null ? null : Json.decode(s); }
		
		/**
		 * Returns whether or not the specified path is a final entry
		 * @param path the full path
		 * @return true if this path exists
		 */
		public abstract boolean containsEntry(String path);
		
		/**
		 * Returns whether or not the specified path exists and is not a final entry (aka: a directory)
		 * @param path the full path
		 * @return true if this path exists
		 */
		public abstract boolean containsPath(String path);
		
		/**
		 * Removes all entries that match the provided path. If the path targets a parent entry (a directory),
		 * all sub-entries are removed recursively.
		 * A path that normalizes to the root targets the whole store: the store either removes every entry, like {@link #clear()},
		 * or refuses it with an {@link IllegalArgumentException}, as each implementation documents.
		 * A null path names nothing: it removes nothing and is silently ignored.
		 * @param path the path entry
		 * @throws IllegalArgumentException if the store refuses the path
		 */
		public abstract void remove(String path);
		
		/**
		 * Lists all final entries (files only) that start with the provided path.
		 * If the path targets a final entry, that entry is returned.
		 * If the path targets a parent entry (a directory), all final entries are returned recursively.
		 * 
		 * <p>The returned entries are the full path to the root.</p>
		 * 
		 * @param path the path entry
		 * @return the list of matching entries
		 */
		public abstract Collection<String> list(String path);
		
		/**
		 * Lists all direct sub-entries of the provided path.
		 * If the provided path is a final entry (a file), an empty list is returned.
		 * Entries that are not final entries (directories) will be suffixed with a <code>/</code> character.
		 * 
		 * <p>The returned entries are relative to the provided path, so if the path "/foo/bar" is provided and a direct child
		 * is "/foo/bar/beef", then "beef" is returned.</p>
		 * 
		 * @param path the path entry
		 * @return the list of direct sub-entries
		 */
		public abstract Collection<String> tree(String path);
		
		/**
		 * Removes all entries in this store
		 */
		public abstract void clear();
		
		/**
		 * Copies all entries from this storage to another storage
		 * @param other the destination storage
		 */
		public void drainTo(Storage.Type other) { drainTo("", other); }
		
		/**
		 * Copies all entries recursively starting at the specified path entry,
		 * from this storage to the other storage
		 * @param path the starting point to copy
		 * @param other the destination storage
		 */
		public void drainTo(String path, Storage.Type other)
		{
			for( String p : list(path) )
				other.put(p, get(p));
		}
		
		/**
		 * Hardcoded category to the {@link Storage} class
		 */
		@Override
		public final String category() { return StringUtils.toLowerCase(Storage.class); }
	}
	
	protected Class<? extends Storage> category() { return Storage.class; }
	
	// =========================================
	//
	// FILESYSTEM IMPLEMENTATION
	//
	// =========================================
	
	/**
	 * The storage that keeps its entries as files under a root folder of the local disk.
	 * 
	 * <p>A root folder that does not exist yet is an empty store: nothing is found or listed, and it is created by the first put.
	 * Clearing the store, or removing the root path, removes every entry and keeps the root folder itself.
	 * A root that exists but is not a folder (a regular file) is refused at creation and on update with an {@link IllegalArgumentException},
	 * and an update refused this way keeps the previous root.</p>
	 * 
	 * <p>Symbolic links are followed and honored, like on Linux, even when they point outside the root:
	 * get, put, containsEntry and containsPath go through links, and so does removing a path that runs through a link
	 * (<code>remove("link/x")</code> deletes at the target); list and tree enter linked folders (like <code>find -L</code>),
	 * and a link back to a folder already on the current walk path (a loop) is not entered again.
	 * Removing a path that is a link removes the link itself, never its target. Clearing the store, removing the root
	 * or removing a folder deletes the links met inside without entering them, so they never delete anything through those links.</p>
	 * 
	 * <p>Tree shows a folder, or a link to a folder, with a trailing <code>/</code> and anything else (a file, a broken link,
	 * a special file) without it. List skips what cannot be read during the walk (a folder that cannot be read, one removed
	 * meanwhile, a loop that cannot be detected) instead of failing.</p>
	 */
	public static class File extends Storage
	{
		public static class Type extends Storage.Type
		{
			private Path path(String path)
			{
				return Path.of(resolve(valueOf("root").asString(), path));
			}
			
			public void put(String path, byte[] content)
			{
				if( path == null ) return;
				if( normalize(path).isEmpty() ) throw new IllegalArgumentException("The path names the root, not an entry: " + path);
				Path p = path(path);
				try
				{
					if( p.getParent() != null )
						Files.createDirectories(p.getParent());
					Files.write(p, content == null ? new byte[0] : content);
				}
				catch(Exception e) { throw new RuntimeException(e); }
			}

			public byte[] get(String path)
			{
				Path p = path(path);
				try
				{
					if( !Files.isRegularFile(p) ) return null;
					return Files.readAllBytes(p);
				}
				catch(Exception e) { throw new RuntimeException(e); }
			}

			public boolean containsEntry(String path)
			{
				Path p = path(path);
				return Files.isRegularFile(p);
			}
			
			public boolean containsPath(String path)
			{
				Path p = path(path);
				return Files.isDirectory(p);
			}

			public void remove(String path)
			{
				if( path == null ) return;
				if( normalize(path).isEmpty() ) { clear(); return; }
				Path p = path(path);
				try
				{
					// a link is removed itself, never entered
					if( Files.isSymbolicLink(p) ) { Files.deleteIfExists(p); return; }
					if( !Files.exists(p) ) return;
					if( Files.isDirectory(p) ) deleteContent(p);
					Files.deleteIfExists(p);
				}
				catch(Exception e) { throw new RuntimeException(e); }
			}
			
			/**
			 * Deletes everything inside the folder. A link met inside is deleted itself without being entered,
			 * so nothing is deleted through a link.
			 * @param folder the folder to empty, kept itself
			 * @throws IOException if the disk cannot be read or written
			 */
			private static void deleteContent(Path folder) throws IOException
			{
				List<Path> children;
				try( Stream<Path> files = Files.list(folder) ) { children = files.collect(Collectors.toList()); }
				catch(java.nio.file.NoSuchFileException e) { return; } // already removed concurrently
				for( Path child : children )
				{
					if( !Files.isSymbolicLink(child) && Files.isDirectory(child) ) deleteContent(child);
					Files.deleteIfExists(child);
				}
			}

			public Collection<String> list(String path) 
			{
				Path p = path(path);
				if( !Files.exists(p) ) return Collections.emptyList();
				
				String root = valueOf("root").asString();
				Collection<String> paths = new LinkedList<String>();
				if( Files.isRegularFile(p) )
				{
					listed(paths, root, p, "");
				}
				else
				{
					walk(p, new ArrayList<Path>(), (f) -> listed(paths, root, f, ""));
				}
				return paths;
			}

			/**
			 * Adds a file found on disk to a listing, relative to a root. A file whose name the storage refuses (a
			 * character that is not printable text) cannot be reached through the storage, and is left out.
			 * @param paths the listing
			 * @param root the root the path is relative to
			 * @param file the file found
			 * @param suffix appended to the relative path, "/" for a folder
			 */
			private static void listed(Collection<String> paths, String root, Path file, String suffix)
			{
				try { paths.add(relativize(root, file.toString()) + suffix); }
				catch(IllegalArgumentException e) { /* not reachable through the storage */ }
			}
			
			/**
			 * Walks the folder recursively and gives every regular file found, following links like <code>find -L</code>.
			 * A folder already on the current walk path (a link loop) is not entered again.
			 * A folder that cannot be read (no permission, removed meanwhile, a path too long from a loop that
			 * cannot be detected) is skipped.
			 * @param folder the folder to walk
			 * @param walking the real paths of the folders on the current walk path
			 * @param found receives every regular file, as a path under the folder
			 */
			private static void walk(Path folder, List<Path> walking, Consumer<Path> found)
			{
				Path real;
				List<Path> children;
				try
				{
					real = folder.toRealPath();
					if( walking.contains(real) ) return;
					try( Stream<Path> files = Files.list(folder) ) { children = files.collect(Collectors.toList()); }
				}
				catch(IOException | UncheckedIOException e) { return; }
				walking.add(real);
				for( Path child : children )
				{
					if( Files.isRegularFile(child) ) found.accept(child);
					else if( Files.isDirectory(child) ) walk(child, walking, found);
				}
				walking.remove(walking.size() - 1);
			}

			public Collection<String> tree(String path) 
			{
				Path p = path(path);
				if( !Files.exists(p) ) return Collections.emptyList();
				
				Collection<String> paths = new LinkedList<String>();
				if( !Files.isDirectory(p) ) return paths;
				try( Stream<Path> files = Files.list(p) )
				{
					files
						.forEach((f) -> {
							listed(paths, p.toString(), f, Files.isDirectory(f) ? "/" : "");
						});
				}
				catch(Exception e) { throw new RuntimeException(e); }
				return paths;
			}

			public void clear()
			{
				Path root = Path.of(valueOf("root").asString());
				if( !Files.isDirectory(root) ) return;
				try { deleteContent(root); }
				catch(Exception e) { throw new RuntimeException(e); }
			}
		}
		
		/**
		 * Refuses a root that exists but is not a folder.
		 * A missing or invalid root is left to the parameter validation.
		 * @param data the creation or update data
		 * @throws IllegalArgumentException if the root exists and is not a folder
		 */
		private static void refuseFileRoot(Data data)
		{
			if( data == null || !data.isMap("parameters") ) return;
			Data root = data.get("parameters").get("root");
			if( root == null || root.isNull() || root.asString().isBlank() ) return;
			
			Path p;
			try { p = Path.of(root.asString()); }
			catch(Exception e) { return; }
			if( Files.exists(p) && !Files.isDirectory(p) )
				throw new IllegalArgumentException("The root exists and is not a folder: " + root.asString());
		}
		
		protected Class<? extends File.Type> defaultTarget() { return File.Type.class; }
		protected Supplier<? extends File.Type> defaultCreator() { return File.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends File.Type> template()
		{
			// the root is checked before the entity is created or updated, so a refused store is never registered
			// and a refused update keeps the previous root
			return (Template<File.Type>) super.template()
				.onValidate((data, existing) -> refuseFileRoot(data))
				.summary("Local file storage")
				.description("This storage is a direct access to the hard drive and stores the content in files as provided by the underlying operating system.")
				.add(new Parameter("root")
					.summary("Root directory")
					.description("The root directory of this storage. All content will be stored as file or directory under this root path. "
						+ "It is required: there is no default, and an empty or blank root is refused. A root that exists but is not a folder is refused at creation.")
					.format(Parameter.Format.TEXT)
					.min(1)
					.rule(Parameter.Rule.NOT_BLANK))
				;
		}
	}
	
	// =========================================
	//
	// MEMORY IMPLEMENTATION
	//
	// =========================================
	
	public static class Memory extends Storage
	{
		public static class Type extends Storage.Type
		{
			private ConcurrentHashMap<String, byte[]> store = new ConcurrentHashMap<>();
			
			public void put(String path, byte[] content)
			{
				if( path == null ) return;
				String p = normalize(path);
				if( p.isEmpty() ) throw new IllegalArgumentException("The path names the root, not an entry: " + path);
				store.put(p, content == null ? new byte[0] : content);
			}
			
			public byte[] get(String path)
			{
				return store.get(normalize(path));
			}
			
			public boolean containsEntry(String path)
			{
				return store.containsKey(normalize(path));
			}
			
			public boolean containsPath(String path)
			{
				path = normalize(path);
				// the root directory always exists
				if( path.isEmpty() ) return true;
				path = path + "/";
				for( String p : store.keySet() )
					if( p.startsWith(path) )
						return true;
				return false;
			}
			
			public Collection<String> list(String path)
			{
				path = normalize(path);
				Collection<String> paths = new LinkedList<String>();
				for( String p : store.keySet() )
				{
					if( within(path, p) )
						paths.add(p);
				}
				return paths;
			}
			
			public Collection<String> tree(String path)
			{
				path = normalize(path);
				
				Collection<String> paths = new LinkedList<String>();
				
				if( store.containsKey(path) ) return paths;
				else
				{
					if( path.length() > 0 ) path += "/";
					for( String p : store.keySet() )
					{
						if( p.length() > path.length() && p.startsWith(path) )
						{
							p = p.substring(path.length());
							int s = p.indexOf('/'); // find next separator
							if( s > -1 ) p = p.substring(0, s+1); // keep trailing separator
							if( p.length() > 0 && !paths.contains(p) ) paths.add(p);
						}
					}
				}
				return paths;
			}
			
			public void remove(String path)
			{
				if( path == null ) return;
				path = normalize(path);
				for( String p : store.keySet() )
				{
					if( within(path, p) )
						store.remove(p);
				}
			}
			
			public void clear()
			{
				store.clear();
			}
		}
		
		protected Class<? extends Memory.Type> defaultTarget() { return Memory.Type.class; }
		protected Supplier<? extends Memory.Type> defaultCreator() { return Memory.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Memory.Type> template()
		{
			return (Template<Memory.Type>) super.template()
				.summary("Memory storage")
				.description("This storage is non-persistent as it stores content directly in the heap memory of the application. However, it is the fastest to read and write data.")
				;
		}
	}
	
	// =========================================
	//
	// DATABASE IMPLEMENTATION
	//
	// =========================================
	
	/**
	 * The storage that keeps its entries as rows of the tables of a database, under the path <code>table/primary key</code>.
	 * 
	 * <p>A read of a path that normalizes to the root, null and blank included as in the other stores, reads the root:
	 * its listings name the tables, and its data is the schema.</p>
	 * 
	 * <p>A put or a remove of a path that normalizes to the root (<code>""</code>, <code>"/"</code>, <code>".."</code>, ...)
	 * is refused with an {@link IllegalArgumentException}: removing the root would drop every table.
	 * {@link Storage.Type#clear()} is the explicit way to empty the store, and it drops every table.</p>
	 * 
	 * <p>A record always holds its primary key, so the empty entry stored by a put with null content is the record
	 * with its primary key only and every other column null: it is inserted, or an existing record has its other
	 * columns set to null. Null content on a table path is refused, a table needs its columns, and so is a record path
	 * that takes its key from the content (a path ending with <code>/</code>): there is no key to take.</p>
	 */
	public static class Database extends Storage
	{
		// SECURITY NOTE : 
		// This class is sql injection prone if the table or column name contains forged values.
		//
		// Although, those are pulled from the database itself using Database.schema().
		// So we assume that the database implementation would not auto-inject itself.
		
		public static class Type extends Storage.Type
		{
			private BiConsumer<Data, Entity> updateHandler;
			private BiConsumer<Void, Entity> removeHandler;
			
			public Type()
			{
				updateHandler = (Data data, Entity entity) ->
				{
					this.schema.set(null);
				};
				
				removeHandler = (Void data, Entity entity) ->
				{
					this.schema.set(null);
					entity.onUpdate().remove(updateHandler);
					entity.onRemove().remove(removeHandler);
					this.db.set(null);
				};
			}
			
			private Path path(String path)
			{
				return Path.of(normalize(path));
			}
			
			/**
			 * The most elements a listing returns: the maximum record count of this storage, or the default one of the
			 * database storages when this storage does not set it
			 * @return the limit, 0 or a negative value for no limit
			 */
			private int limit()
			{
				Data own = valueOf("maxRecords");
				if( own == null || own.isNull() || own.isEmpty() ) return Manager.of(Config.class).get(Database.class, "maxrecords").asInt();
				return own.asInt();
			}
			
			private AtomicReference<Data> schema = new AtomicReference<>();
			private Data schema()
			{
				Data s = schema.get();
				if( s != null ) return s;
				
				synchronized(schema)
				{
					if( schema.get() == null )
					{
						try { schema.set(db().schema()); }
						catch(Exception e) { throw new RuntimeException("Database schema unavailable", e); }
					}
				}
				
				return schema.get();
			}
			
			private AtomicReference<aeonics.entity.Database.Type> db = new AtomicReference<>();
			private aeonics.entity.Database.Type db()
			{
				aeonics.entity.Database.Type db = firstRelation("database");
				aeonics.entity.Database.Type cache = this.db.get();
				if( db != cache )
				{
					if( cache != null )
					{
						cache.onRemove().remove(removeHandler);
						cache.onUpdate().remove(updateHandler);
					}
					if( db != null )
					{
						db.onRemove().then(removeHandler);
						db.onUpdate().then(updateHandler);
					}
					this.schema.set(null);
					this.db.set(db);
				}
				if( db == null ) throw new IllegalStateException("Underlying database is not ready");
				
				return db;
			}
			
			@Override
			public void put(String path, Data content)
			{
				if( path == null ) return;
				if( path.isBlank() ) throw new IllegalArgumentException("Invalid path " + path);
				if( path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				if( normalize(path).isEmpty() ) throw new IllegalArgumentException("The path names the root, not an entry: " + path);
				
				// null content is an empty record: the primary key only, every other column null
				boolean empty = content == null;
				if( empty ) content = Data.map();
				
				Path p = path(path);
				if( p.getNameCount() == 2 || (p.getNameCount() == 1 && path.endsWith("/")) )
				{
					try
					{
						// add or update row
						String table = p.getName(0).toString();
						
						// the path was ending with '/' so we append the id from the data itself
						if( p.getNameCount() == 1 )
						{
							String tmp = p.getName(0).toString();
							boolean fixed = false;
							for( Data t : schema() )
							{
								if( tmp.equalsIgnoreCase(t.asString("name")) )
								{
									for( Data c : t.get("columns") )
									{
										if( c.asBool("primary") )
										{
											for( Map.Entry<String, Data> entry : content.entrySet() )
											{
												if( entry.getKey().equalsIgnoreCase(c.asString("name")) )
												{
													path += entry.getValue().asString();
													p = path(path);
													fixed = true;
												}
											}
										}
									}
								}
							}
							if( !fixed ) throw new IllegalArgumentException("Unknown table, or no primary key in the content, for a record of " + tmp);
						}
						
						String id = p.getName(1).toString();
						
						for( Data t : schema() )
						{
							if( table.equalsIgnoreCase(t.asString("name")) )
							{
								if( containsEntry(path) )
								{
									// UPDATE
									String sql = "UPDATE " + t.asString("name") + " SET ";
									List<Object> params = new ArrayList<>();
									int cleared = 0;
									String where = " WHERE ";
									for( Data c : t.get("columns") )
									{
										if( c.asBool("primary") ) where += c.asString("name") + " = ?";
										else if( empty ) { sql += c.asString("name") + " = NULL,"; cleared++; }
										for( Map.Entry<String, Data> entry : content.entrySet() )
										{
											if( entry.getKey().equalsIgnoreCase(c.asString("name")) )
											{
												sql += c.asString("name") + " = ?,";
												params.add(entry.getValue().asString());
											}
										}
									}
									if( params.size() == 0 && cleared == 0 ) return; // nothing to update
									sql = sql.substring(0, sql.length() - 1);
									params.add(id);
									
									db().query(sql + where, params);
									return;
								}
								else
								{
									// INSERT
									String sql = "INSERT INTO " + t.asString("name") + " ("; 
									String values = ") VALUES (";
									List<Object> params = new ArrayList<>();
									boolean primarySet = false;
									String primaryName = null;
									for( Data c : t.get("columns") )
									{
										if( c.asBool("primary") ) primaryName = c.asString("name");
										for( Map.Entry<String, Data> entry : content.entrySet() )
										{
											if( entry.getKey().equalsIgnoreCase(c.asString("name")) )
											{
												if( c.asBool("primary") ) primarySet = true;
												
												sql += c.asString("name") + ",";
												values += "?,";
												params.add(entry.getValue().asString());
											}
										}
									}
									if( params.size() == 0 && primarySet ) return; // nothing to insert
									if( !primarySet )
									{
										sql += primaryName + ",";
										values += "?,";
										params.add(id);
									}
									sql = sql.substring(0, sql.length() - 1);
									values = values.substring(0, values.length() - 1);
									
									db().query(sql + values + ")", params);
									return;
								}
							}
						}
					}
					catch(IllegalArgumentException e) { throw e; }
					catch(Exception e)
					{
						throw new RuntimeException(e); 
					}
				}
				else if( p.getNameCount() == 1 )
				{
					// add table
					String table = p.getName(0).toString();
					if( !StringUtils.isComposedOf(table, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890_") ) throw new IllegalArgumentException("Illegal table name " + table);
					
					if( !content.isList("columns") ) throw new IllegalArgumentException("Missing or invalid 'columns' definition");
					
					String sql = "CREATE TABLE " + table + " (";
					String primary = "PRIMARY KEY (";
					for( Data c : content.get("columns") )
					{
						if( !c.containsKey("name") ) throw new IllegalArgumentException("Missing column name");
						if( !StringUtils.isComposedOf(c.asString("name"), "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890_") ) throw new IllegalArgumentException("Illegal column name " + c.asString("name"));
						
						sql += c.asString("name") + " ";
						
						JDBCType type = null;
						if( c.containsKey("type") )
							type = JDBCType.valueOf(c.asString("type"));
						else
							type = JDBCType.NVARCHAR;
						
						sql += type.getName();
						
						if( c.containsKey("size") )
							sql += "(" + c.asInt("size") + ")";
							
						if( c.containsKey("null") && !c.asBool("null") )
							sql += " NOT NULL";
						
						if( c.containsKey("primary") && c.asBool("primary") )
							primary += c.asString("name") + "))";
						
						sql += ", ";
					}
					
					try { db().query(sql + primary); }
					catch(Exception e) { throw new RuntimeException(e); }
				}
				else
					throw new IllegalArgumentException("Invalid path " + path);
			}
			
			@Override
			public void put(String path, String content) { if( path != null ) put(path, content == null ? (Data) null : Json.decode(content)); }
			
			public void put(String path, byte[] content) { if( path != null ) put(path, content == null ? (Data) null : Json.decode(new String(content, StandardCharsets.UTF_8))); }

			@Override
			public Data getData(String path)
			{
				if( path != null && path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				
				Path p = path(path);
				if( p.getNameCount() > 2 ) return null;
				
				// root = schema
				if( p.getNameCount() == 0 || p.equals(Path.of("")) ) return schema().clone();
				
				// table = definition
				if( p.getNameCount() == 1 )
				{
					String table = p.getName(0).toString();
					for( Data t : schema() )
					{
						if( table.equalsIgnoreCase(t.asString("name")) )
						{
							return t.clone();
						}
					}
					return null;
				}
				
				try
				{
					String table = p.getName(0).toString();
					String id = p.getName(1).toString();
					
					for( Data t : schema() )
					{
						if( table.equalsIgnoreCase(t.asString("name")) )
						{
							for( Data c : t.get("columns") )
							{
								if( c.asBool("primary") )
								{
									Data rows = db().query("SELECT * FROM " + t.asString("name") + " WHERE " + c.asString("name") + " = ?", id);
									if( rows.isEmpty() ) return null;
									else return rows.get(0);
								}
							}
						}
					}
					
					return null;
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).finer(Database.class, e);
					return null;
				}
			}
			
			@Override
			public String getString(String path)
			{
				Data data = getData(path);
				if( data == null ) return null;
				else return data.toString();
			}

			public byte[] get(String path)
			{
				Data data = getData(path);
				if( data == null ) return null;
				else return data.toString().getBytes(StandardCharsets.UTF_8);
			}

			public boolean containsEntry(String path)
			{
				if( path == null || path.isBlank() ) return false;
				if( path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				
				Path p = path(path);
				if( p.getNameCount() != 2 ) return false;
				
				try
				{
					String table = p.getName(0).toString();
					String id = p.getName(1).toString();
					
					for( Data t : schema() )
					{
						if( table.equalsIgnoreCase(t.asString("name")) )
						{
							for( Data c : t.get("columns") )
							{
								if( c.asBool("primary") )
								{
									Data rows = db().query("SELECT " + c.asString("name") + " FROM " + t.asString("name") + " WHERE " + c.asString("name") + " = ?", id);
									return rows.size() == 1;
								}
							}
						}
					}
					
					return false;
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).finer(Database.class, e);
					return false;
				}
			}

			public boolean containsPath(String path)
			{
				if( path != null && path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				
				Path p = path(path);
				if( p.getNameCount() == 0 || p.equals(Path.of("")) ) return true;
				if( p.getNameCount() != 1 ) return false;
				
				try
				{
					String table = p.getName(0).toString();
					
					for( Data t : schema() )
					{
						if( table.equalsIgnoreCase(t.asString("name")) )
						{
							return true;
						}
					}
					
					return false;
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).finer(Database.class, e);
					return false;
				}
			}

			public void remove(String path)
			{
				if( path == null ) return;
				if( path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				
				if( normalize(path).isEmpty() ) throw new IllegalArgumentException("Removing the root is refused, use clear to empty the store: " + path);
				Path p = path(path);
				if( p.getNameCount() > 2 ) return;
				
				try
				{
					String table = p.getName(0).toString();
					String id = p.getNameCount() == 2 ? p.getName(1).toString() : null;
					
					for( Data t : schema() )
					{
						if( table.equalsIgnoreCase(t.asString("name")) )
						{
							if( id == null )
							{
								db().query("TRUNCATE TABLE " + t.asString("name"));
								return;
							}
							
							for( Data c : t.get("columns") )
							{
								if( c.asBool("primary") )
								{
									db().query("DELETE FROM " + t.asString("name") + " WHERE " + c.asString("name") + " = ?", id);
									return;
								}
							}
						}
					}
				}
				catch(Exception e)
				{
					Manager.of(Logger.class).finer(Database.class, e);
				}
			}

			public Collection<String> list(String path)
			{
				if( path != null && path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				
				Path p = path(path);
				if( p.getNameCount() >= 2 ) return Collections.emptyList();
				else if( p.getNameCount() == 0 || p.equals(Path.of("")) )
				{
					int limit = limit();
					List<String> all = new ArrayList<>();
					for( Data t : schema() )
					{
						String table = t.asString("name") + "/";
						all.addAll(
							tree(table).stream().map(id -> table.concat(id)).collect(Collectors.toList())
						);
						if( limit > 0 && all.size() >= limit ) return new ArrayList<>(all.subList(0, limit));
					}
					return all;
				}
				else if( p.getNameCount() == 1 )
				{
					String table = p.getName(0).toString() + "/";
					return tree(path).stream().map(id -> table.concat(id)).collect(Collectors.toList());
				}
				else if( p.getNameCount() == 2 && containsEntry(path) )
					return Arrays.asList(path);
				
				return Collections.emptyList();
			}

			public Collection<String> tree(String path)
			{
				if( path != null && path.endsWith(".json") ) path = path.substring(0, path.length()-5);
				
				Path p = path(path);
				if( p.getNameCount() >= 2 ) return Collections.emptyList();
		
				List<String> list = new ArrayList<>();
				if( p.getNameCount() == 0 || p.equals(Path.of("")) )
				{
					for( Data t : schema() )
						list.add(t.asString("name") + "/");
					return list;
				}
				else if( p.getNameCount() == 1 )
				{
					String table = p.getName(0).toString();
					for( Data t : schema() )
					{
						if( table.equalsIgnoreCase(t.asString("name")) )
						{
							String primary = null;
							for( Data c : t.get("columns") )
								if( c.asBool("primary") )
									primary = c.asString("name");
							if( primary == null )
								return Collections.emptyList();
							
							String sql = "SELECT " + primary + " FROM " + t.asString("name") + " ORDER BY " + primary + " ASC";
							
							try
							{
								Data rows = db().rows(limit(), sql); 
							
								for( Data row : rows )
									list.add(row.asString(primary));
								return list;
							}
							catch(Exception e) { throw new RuntimeException(e); }
						}
					}
				}
				
				return Collections.emptyList();
			}

			/**
			 * Drops every table of the database, then resets the cached schema, whether or not every drop succeeded,
			 * so that the next use reads the tables that are left.
			 * @throws RuntimeException if the schema cannot be read or a table cannot be dropped, the first failure as
			 * its cause
			 */
			public void clear()
			{
				RuntimeException failure = null;
				try
				{
					for( Data t : schema() )
					{
						try { db().query("DROP TABLE " + t.asString("name")); }
						catch(Exception e)
						{
							if( failure == null ) failure = new RuntimeException("The database storage could not be cleared", e);
							else failure.addSuppressed(e);
						}
					}
				}
				finally
				{
					schema.set(null);
				}
				if( failure != null ) throw failure;
			}
		}
		
		protected Class<? extends Database.Type> defaultTarget() { return Database.Type.class; }
		protected Supplier<? extends Database.Type> defaultCreator() { return Database.Type::new; }
		
		@SuppressWarnings("unchecked")
		@Override
		public Template<? extends Database.Type> template()
		{
			return (Template<Database.Type>) super.template()
				.summary("Database storage")
				.description("This storage uses a database connection to store data. Therefore, the path structure is limited and must always start with the table name and "
					+ "then the primary key of the record of interest. This also implies that this storage is only compatible with tables that define one simple primary key "
					+ "(no composite primary key is supported). In order to improve performance, this storage keeps a cache of the database schema. This cache is "
					+ "populated at first use and refreshed whenever the underlying database entity is updated.")
				.add(new Relationship("database")
					.category(aeonics.entity.Database.class)
					.summary("Database")
					.description("The target underlying database")
					.min(1).max(1))
				.add(new Parameter("maxRecords")
					.summary("Maximum record count")
					.description("When listing the content of the storage, a database may have a large number of rows. This parameter limits the number of returned "
						+ "elements. The elements are always sorted in ascending order. Setting this parameter to 0 or a negative value means unlimited. "
						+ "When it is not set, the default maximum record count of the database storages applies.")
					.format(Parameter.Format.NUMBER)
					.rule(Parameter.Rule.INTEGER)
					.optional(true))
				.config(Database.class, new Parameter("maxrecords")
					.summary("Default maximum record count")
					.description("The maximum record count of every database storage that does not set its own: the most elements a listing of the storage "
						+ "returns. Setting this parameter to 0 or a negative value means unlimited.")
					.format(Parameter.Format.NUMBER)
					.rule(Parameter.Rule.INTEGER)
					.defaultValue(1000))
				;
		}
	}
}
