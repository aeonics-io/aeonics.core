package aeonics.manager;

import java.util.LinkedHashMap;
import java.util.Map;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.template.Parameter;
import aeonics.util.Tuples.Tuple;
import aeonics.util.Functions.BiConsumer;

/**
 * Manages common configuration parameters for all entity instances.
 * The configuration parameters are typically grouped by entity type.
 * Entities have the possibility to {@link #watch(String, String, BiConsumer)} a specified value and
 * be notified when the value changes.
 * 
 * <p>The official parameter name is based on a category linked to a class type and a final friendly name.
 * The resulting string can be obrained from {@link #implodeName(Class, String)}.
 * The other way around, the couple of category/name can be retreived using {@link #explodeName(String)}.</p> 
 */
public abstract class Config extends Manager.Type
{
	/**
	 * Standard config name sanitization.
	 * Replaces all non alphanumeric characters with a "." (dot) character and converts to lower case, and skips all whitespace characters.
	 * @param name the input name
	 * @return the sanitized name
	 */
	public static final String sanitize(String name)
	{
		StringBuilder sb = new StringBuilder(name.length());
		for( int i = 0; i < name.length(); i++ )
		{
			char c = name.charAt(i);
			if (Character.isWhitespace(c))
				continue;
			else if( c >= 'a' && c <= 'z' || c >= '0' && c <= '9' )
				sb.append(c);
			else if( c >= 'A' && c <= 'Z' )
				sb.append((char)(c + 32)); // ASCII lowercase conversion
			else
				sb.append('.');
		}
		return sb.toString();
	}
	
	/**
	 * Hardcoded manager type
	 */
	public final Class<? extends Manager.Type> manager() { return Config.class; }
	
	/**
	 * Returns the current active instance of this manager type.
	 * @return the current active instance of this manager type
	 */
	public static Config get() { return Manager.of(Config.class); }
	
	/**
	 * Returns the normalized imploded parameter name based on the type and friendly name.
	 * @see #explodeName(String)
	 * @see #sanitize(String)
	 * @param type the parameter type
	 * @param name the parameter friendly name
	 * @return the normalized parameter name
	 */
	public static String implodeName(Class<?> type, String name) { return implodeName(sanitize(type.getName()), name); }
	
	/**
	 * Returns the normalized imploded parameter name based on the type and friendly name.
	 * @see #explodeName(String)
	 * @see #sanitize(String)
	 * @param type the parameter type 
	 * @param name the parameter friendly name
	 * @return the normalized parameter name
	 */
	public static String implodeName(String type, String name) { return sanitize(type) + ":" + sanitize(name); }
	
	/**
	 * Returns the normalized imploded parameter name based on the normalized exploded name.
	 * @see #implodeName(Class, String)
	 * @param name the parameter friendly name
	 * @return the normalized parameter name
	 */
	public static String implodeName(Tuple<String, String> name) { return name.a + ":" + name.b; }
	
	/**
	 * Returns the normalized exploded parameter name based on the imploded name.
	 * @see #implodeName(Class, String)
	 * @param name the imploded parameter name
	 * @return the normalized parameter name
	 */
	public static Tuple<String, String> explodeName(String name)
	{
		int delimiter = name.indexOf(':');
		
		// there was no ':' so split based on the last '.' instead
		if( delimiter < 0 ) delimiter = name.lastIndexOf('.');
		
		// there was no '.'
		if( delimiter < 0 )
			return Tuple.of("system", sanitize(name));
		else
			return Tuple.of(sanitize(name.substring(0, delimiter)), sanitize(name.substring(delimiter+1)));
	}
	
	/**
	 * Declares a new common configuration parameter for the target entity type.
	 * Redeclaring an existing parameter does not change the value set, only the definition. A parameter holds no value
	 * until one is set: its default applies, the one of the current definition. A value set before the declaration
	 * (for instance imported from the environment or the system properties) is checked against the definition: when
	 * it is refused, the refusal is logged with the parameter name and the value is cleared, so the default applies.
	 * The definition also decides whether the value is written to snapshots ({@link Parameter#snapshotable()}): a value
	 * whose parameter was never declared is not.
	 * @param type the entity type (will be sanitized).
	 * @param parameter the parameter definition
	 * @see #sanitize(String)
	 */
	public abstract void declare(String type, Parameter parameter);
	
	/**
	 * Declares a new common configuration parameter for the target entity type.
	 * Redeclaring an existing parameter does not change the value set, only the definition. A parameter holds no value
	 * until one is set: its default applies, the one of the current definition. A value set before the declaration
	 * (for instance imported from the environment or the system properties) is checked against the definition: when
	 * it is refused, the refusal is logged with the parameter name and the value is cleared, so the default applies.
	 * The definition also decides whether the value is written to snapshots ({@link Parameter#snapshotable()}): a value
	 * whose parameter was never declared is not.
	 * @param type the entity type
	 * @param parameter the parameter definition
	 */
	public void declare(Class<?> type, Parameter parameter)
	{
		declare(type.getName(), parameter);
	}
	
	/**
	 * Returns the parameter definition for the target entity type.
	 * @param type the entity type (will be sanitized)
	 * @param parameter the parameter name (will be sanitized)
	 * @return the parameter definition or null if the parameter is not found
	 * @see #sanitize(String)
	 */
	public abstract Parameter definition(String type, String parameter);
	
	/**
	 * Returns the parameter definition for the target entity type.
	 * @param type the entity type (will be sanitized)
	 * @param parameter the parameter name (will be sanitized)
	 * @return the parameter definition or null if the parameter is not found
	 * @see #sanitize(String)
	 */
	public Parameter definition(Class<?> type, String parameter)
	{
		return definition(type.getName(), parameter);
	}
	
	/**
	 * Returns the parameter definition for the specified concatenated key.
	 * The key will be sanitized and split by '.': <code>Entity.Type.NAME</code> will be converted to the configuration 
	 * parameter <code>entity type &gt; name</code>
	 * @param key the parameter name (will be sanitized)
	 * @return the parameter definition or null if the parameter is not found
	 * @see #sanitize(String)
	 */
	public Parameter definition(String key)
	{
		if( key == null || key.isBlank() ) return null;
		
		Tuple<String, String> name = explodeName(key);
		
		return definition(name.a, name.b);
	}
	
	/**
	 * Fetches the configuration parameter value for the specified entity type and parameter name.
	 * @param type the entity type (will be sanitized)
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return the configuration parameter value, its default value when none is set, or {@link Data#empty()} if there
	 * is neither
	 * @see #sanitize(String)
	 */
	public abstract Data get(String type, String name);
	
	/**
	 * Fetches the configuration parameter value for the specified entity type and parameter name.
	 * @param type the entity type
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return the configuration parameter value, its default value when none is set, or {@link Data#empty()} if there
	 * is neither
	 * @see #sanitize(String)
	 */
	public Data get(Class<?> type, String name)
	{
		return get(type.getName(), name);
	}
	
	/**
	 * Fetches the configuration parameter value for the specified entity type and parameter name.
	 * @param entity the entity instance. Its {@link Entity#type()} method will be used.
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return the configuration parameter value, its default value when none is set, or {@link Data#empty()} if there
	 * is neither
	 * @see #sanitize(String)
	 */
	public Data get(Entity entity, String name)
	{
		return get(entity.type(), name);
	}
	
	/**
	 * Fetches the configuration parameter value for the specified concatenated key.
	 * The key will be sanitized and split by '.': <code>Entity.Type.NAME</code> will be converted to the configuration 
	 * parameter <code>entity type &gt; name</code>
	 * @param key the parameter name (will be sanitized)
	 * @return the configuration parameter value, its default value when none is set, or {@link Data#empty()} if there
	 * is neither
	 * @see #sanitize(String)
	 */
	public Data get(String key)
	{
		if( key == null || key.isBlank() ) return Data.empty();
		
		Tuple<String, String> name = explodeName(key);
		
		return get(name.a, name.b);
	}
	
	/**
	 * Checks if the configuration parameter for the specified entity type and parameter name exists: declared, or
	 * with a value set. A parameter that is only watched does not exist.
	 * @param type the entity type (will be sanitized)
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return true if the configuration parameter exists, regardless of its value
	 * @see #sanitize(String)
	 */
	public abstract boolean contains(String type, String name);
	
	/**
	 * Checks if the configuration parameter for the specified entity type and parameter name was declared
	 * ({@link #declare(String, Parameter)}). A value set or watched without a declaration does not declare it.
	 * @param type the entity type (will be sanitized)
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return true if the configuration parameter is declared
	 * @see #declare(String, Parameter)
	 */
	public abstract boolean declared(String type, String name);
	
	/**
	 * Checks if the configuration parameter for the specified entity type and parameter name exists: declared, or
	 * with a value set. A parameter that is only watched does not exist.
	 * @param type the entity type
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return true if the configuration parameter exists, regardless of its value
	 * @see #sanitize(String)
	 */
	public boolean contains(Class<?> type, String name)
	{
		return contains(type.getName(), name);
	}
	
	/**
	 * Checks if the configuration parameter for the specified entity type and parameter name exists: declared, or
	 * with a value set. A parameter that is only watched does not exist.
	 * @param entity the entity instance. Its {@link Entity#type()} method will be used.
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return true if the configuration parameter exists, regardless of its value
	 * @see #sanitize(String)
	 */
	public boolean contains(Entity entity, String name)
	{
		return contains(entity.type(), name);
	}
	
	/**
	 * Checks if the configuration parameter for the specified concatenated key exists: declared, or with a value set.
	 * A parameter that is only watched does not exist.
	 * The key will be sanitized and split by '.': <code>Entity.Type.NAME</code> will be converted to the configuration 
	 * parameter <code>entity type &gt; name</code>
	 * @param key the parameter name (will be sanitized)
	 * @return true if the configuration parameter exists, regardless of its value
	 * @see #sanitize(String)
	 */
	public boolean contains(String key)
	{
		if( key == null || key.isBlank() ) return false;
		
		Tuple<String, String> name = explodeName(key);
		
		return contains(name.a, name.b);
	}
	
	/**
	 * Sets the value of the specified configuration parameter. A null value clears the value set: the default
	 * applies, and must be accepted by the definition.
	 * @param type the entity type (will be sanitized)
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @param value the new parameter value
	 * @return the previous value associated with that parameter if any
	 * @throws IllegalArgumentException if the value does not match the parameter requirements
	 * @see #sanitize(String)
	 */
	public abstract Data set(String type, String name, Object value);
	
	/**
	 * Sets the value of the specified configuration parameter. A null value clears the value set: the default
	 * applies, and must be accepted by the definition.
	 * @param type the entity type
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @param value the new parameter value
	 * @return the previous value associated with that parameter if any
	 * @throws IllegalArgumentException if the value does not match the parameter requirements
	 * @see #sanitize(String)
	 */
	public Data set(Class<?> type, String name, Object value)
	{
		return set(type.getName(), name, value);
	}
	
	/**
	 * Sets the value of the specified configuration parameter. A null value clears the value set: the default
	 * applies, and must be accepted by the definition.
	 * @param entity the entity instance. Its {@link Entity#type()} method will be used.
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @param value the new parameter value
	 * @return the previous value associated with that parameter if any
	 * @throws IllegalArgumentException if the value does not match the parameter requirements
	 * @see #sanitize(String)
	 */
	public Data set(Entity entity, String name, Object value)
	{
		return set(entity.type(), name, value);
	}
	
	/**
	 * Sets the value of the specified concatenated configuration parameter. A null value clears the value set: the
	 * default applies, and must be accepted by the definition.
	 * The key will be sanitized and split by '.': <code>Entity.Type.NAME</code> will be converted 
	 * to the configuration parameter <code>entity type &gt; name</code>
	 * @param key the parameter name (will be sanitized)
	 * @param value the new parameter value
	 * @return the previous value associated with that parameter if any, or null if the key is invalid
	 * @see #sanitize(String)
	 */
	public Data set(String key, Object value)
	{
		if( key == null || key.isBlank() ) return null;
		
		Tuple<String, String> name = explodeName(key);
		
		return set(name.a, name.b, value);
	}
	
	/**
	 * Removes the specified configuration parameter entirely: its value, its declaration and its watchers, which are
	 * told the removal with a null value. To clear the value only, set it to null.
	 * @param type the entity type (will be sanitized)
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return the previous value associated with that parameter if any
	 * @see #sanitize(String)
	 */
	public abstract Data remove(String type, String name);
	
	/**
	 * Removes the specified configuration parameter entirely: its value, its declaration and its watchers, which are
	 * told the removal with a null value. To clear the value only, set it to null.
	 * @param type the entity type
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return the previous value associated with that parameter if any
	 * @see #sanitize(String)
	 */
	public Data remove(Class<?> type, String name)
	{
		return remove(type.getName(), name);
	}
	
	/**
	 * Removes the specified configuration parameter entirely: its value, its declaration and its watchers, which are
	 * told the removal with a null value. To clear the value only, set it to null.
	 * @param entity the entity instance. Its {@link Entity#type()} method will be used.
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @return the previous value associated with that parameter if any
	 * @see #sanitize(String)
	 */
	public Data remove(Entity entity, String name)
	{
		return remove(entity.type(), name);
	}
	
	/**
	 * Removes the specified concatenated configuration parameter entirely: its value, its declaration and its
	 * watchers, which are told the removal with a null value. To clear the value only, set it to null.
	 * The key will be sanitized an split by '.': <code>Entity.Type.NAME</code> will be converted 
	 * to the configuration parameter <code>entity type &gt; name</code>
	 * @param key the parameter name (will be sanitized)
	 * @return the previous value associated with that parameter if any
	 * @see #sanitize(String)
	 */
	public Data remove(String key)
	{
		if( key == null || key.isBlank() ) return null;
		
		Tuple<String, String> name = explodeName(key);
		
		return remove(name.a, name.b);
	}
	
	/**
	 * Adds a callback that will be triggered when the config value changes. The callback is told the current value
	 * as soon as it is added, then each new value, and null when the parameter is removed. The value is the one a
	 * {@link #get(String, String) read} returns: the value set, or else the default, or else an empty value, never
	 * null before a removal. A change that leaves that value as it was is not told. Callbacks are called outside of
	 * any lock: they may change the configuration in turn.
	 * The key will be sanitized and split by '.': <code>Entity.Type.NAME</code> will be converted 
	 * to the configuration parameter <code>entity type &gt; name</code>
	 * @param key the parameter name (will be sanitized)
	 * @param callback the callback function, it will receive a {@link Tuple} with the full config key and the value
	 * @see #sanitize(String)
	 */
	public void watch(String key, BiConsumer<String, Data> callback)
	{
		if( key == null || key.isBlank() ) return;
		
		Tuple<String, String> name = explodeName(key);
		
		watch(name.a, name.b, callback);
	}
	
	/**
	 * Adds a callback that will be triggered when the config value changes. The callback is told the current value
	 * as soon as it is added, then each new value, and null when the parameter is removed. The value is the one a
	 * {@link #get(String, String) read} returns: the value set, or else the default, or else an empty value, never
	 * null before a removal. A change that leaves that value as it was is not told. Callbacks are called outside of
	 * any lock: they may change the configuration in turn.
	 * @param type the entity type
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @param callback the callback function, it will receive a {@link Tuple} with the full config key and the value
	 * @see #sanitize(String)
	 */
	public void watch(Class<?> type, String name, BiConsumer<String, Data> callback)
	{
		watch(type.getName(), name, callback);
	}
	
	/**
	 * Adds a callback that will be triggered when the config value changes. The callback is told the current value
	 * as soon as it is added, then each new value, and null when the parameter is removed. The value is the one a
	 * {@link #get(String, String) read} returns: the value set, or else the default, or else an empty value, never
	 * null before a removal. A change that leaves that value as it was is not told. Callbacks are called outside of
	 * any lock: they may change the configuration in turn.
	 * @param entity the entity instance. Its {@link Entity#type()} method will be used.
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @param callback the callback function, it will receive a {@link Tuple} with the full config key and the value
	 * @see #sanitize(String)
	 */
	public void watch(Entity entity, String name, BiConsumer<String, Data> callback)
	{
		watch(entity.type(), name, callback);
	}
	
	/**
	 * Adds a callback that will be triggered when the config value changes. The callback is told the current value
	 * as soon as it is added, then each new value, and null when the parameter is removed. The value is the one a
	 * {@link #get(String, String) read} returns: the value set, or else the default, or else an empty value, never
	 * null before a removal. A change that leaves that value as it was is not told. Callbacks are called outside of
	 * any lock: they may change the configuration in turn.
	 * @param type the entity type (will be sanitized)
	 * @param name the name of the configuration parameter (will be sanitized)
	 * @param callback the callback function, it will receive a {@link Tuple} with the full config key and the value
	 * @see #sanitize(String)
	 */
	public abstract void watch(String type, String name, BiConsumer<String, Data> callback);
	
	/**
	 * Returns all the values for all the parameters of the given entity type, by sanitized parameter name: the value
	 * set, or null when none is set (the default applies). A parameter that is only watched is not listed.
	 * @param type the entity type (will be sanitized)
	 * @return all matching parameters and their value
	 * @see #sanitize(String)
	 */
	public abstract Map<String, Data> all(String type);
	
	/**
	 * Returns all the values for all the parameters of the given entity type, by sanitized parameter name: the value
	 * set, or null when none is set (the default applies). A parameter that is only watched is not listed.
	 * @param type the entity type
	 * @return all matching parameters and their value
	 */
	public Map<String, Data> all(Class<?> type)
	{
		return all(type.getName());
	}
	
	/**
	 * Returns all the values for all the parameters of the given entity type, by sanitized parameter name: the value
	 * set, or null when none is set (the default applies). A parameter that is only watched is not listed.
	 * @param entity the entity instance. Its {@link Entity#type()} method will be used.
	 * @return all matching parameters and their value
	 */
	public Map<String, Data> all(Entity entity)
	{
		return all(entity.type());
	}
	
	/**
	 * Returns all the values for all the parameters of all entity types, as {@link #all(String)} does.
	 * @return all parameters and their value grouped by entity type
	 */
	public abstract Map<String, Map<String, Data>> all();
	
	/**
	 * Whether a sanitized type or parameter name has no empty part: not blank, and no leading, trailing or double dot.
	 * @param name the sanitized name
	 * @return true if the name is well formed
	 */
	private static boolean wellFormed(String name)
	{
		return !name.isEmpty() && !name.startsWith(".") && !name.endsWith(".") && !name.contains("..");
	}
	
	/**
	 * Imports the environment variables, then the system properties, whose name starts with the given prefix (ignoring
	 * case): a system property replaces an environment variable of the same name. Nothing else of the process
	 * environment is imported, so each plugin imports its own prefix explicitly.
	 * <p>A double underscore separates the entity type from the parameter name, and each side is sanitized (a single
	 * underscore becomes a dot): <code>PREFIX_ENTITY_TYPE__PARAMETER_NAME</code> becomes the parameter
	 * <code>parameter.name</code> of the entity type <code>prefix.entity.type</code>. The same name works as an
	 * environment variable and as a system property. A name without a double underscore is not a configuration value
	 * and is not imported (secrets read directly by their name, for one).</p>
	 * <p>An imported value whose parameter is not declared is not written to snapshots until a declaration says otherwise,
	 * and a declaration checks it against its rules. A value that an existing declaration refuses is not imported: the
	 * refusal is logged with the parameter name and the current value is kept.</p>
	 * <p>This is meant for the boot (the LOAD phase), before a snapshot is restored: the restored values then take
	 * precedence over the environment. A later import replaces the values in place.</p>
	 * @param prefix the name prefix, for instance <code>AEONICS_</code>
	 * @throws IllegalArgumentException if the prefix is null or blank: that would import the whole environment
	 */
	public void importEnvironment(String prefix)
	{
		if( prefix == null || prefix.isBlank() ) throw new IllegalArgumentException("A prefix is required to import the environment");
		
		Map<String, String> values = new LinkedHashMap<>();
		for( Map.Entry<String, String> entry : System.getenv().entrySet() )
			if( entry.getKey().regionMatches(true, 0, prefix, 0, prefix.length()) )
				values.put(entry.getKey(), entry.getValue());
		for( Map.Entry<Object, Object> entry : System.getProperties().entrySet() )
			if( entry.getKey().toString().regionMatches(true, 0, prefix, 0, prefix.length()) )
				values.put(entry.getKey().toString(), entry.getValue().toString());
		
		for( Map.Entry<String, String> entry : values.entrySet() )
		{
			String name = entry.getKey();
			// the type always extends past the prefix
			int boundary = name.indexOf("__", prefix.length());
			if( boundary < 0 ) continue;
			
			String type = sanitize(name.substring(0, boundary));
			String parameter = sanitize(name.substring(boundary + 2));
			if( !wellFormed(type) || !wellFormed(parameter) )
			{
				Manager.of(Logger.class).warning(Config.class, "Configuration value {} not imported: the entity type or the parameter name is empty or has an empty part", name);
				continue;
			}
			
			String key = implodeName(type, parameter);
			try { set(key, entry.getValue()); }
			catch(RuntimeException e) { Manager.of(Logger.class).warning(Config.class, "Configuration value {} not imported: {}", key, e.getMessage()); }
		}
	}
}
