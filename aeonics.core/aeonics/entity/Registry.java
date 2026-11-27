package aeonics.entity;

import java.io.Closeable;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import aeonics.data.Data;
import aeonics.template.Item;
import aeonics.util.Callback;
import aeonics.util.Exportable;
import aeonics.util.StringUtils;

/**
 * The registry contains the list of all {@link Entity} that have been populated based on user input.
 * The registry is organised by {@link Entity#category()}.
 * @param <T> the entity category
 */
@SuppressWarnings("unchecked")
public class Registry<T extends Entity> implements Iterable<T>, Exportable
{
	/**
	 * Holds the different registry categories.
	 */
	private static Map<String, Registry<? extends Entity>> registries = new ConcurrentHashMap<>();
	
	/**
	 * Fetches the registry of the given entity category.
	 * This is the same as calling <code>of(StringUtils.toLowerCase(category))</code>
	 * @param <U> The entity category
	 * @param category The entity category
	 * @return The registry containing all {@link Entity} for the specified category
	 */
	public static <U extends Entity> Registry<U> of(Class<? extends Item<U>> category) { return of(StringUtils.toLowerCase(category)); }
	
	/**
	 * Fetches the registry of the given entity category.
	 * @param <U> The entity category
	 * @param type The entity category (should be or will be converted to lower case)
	 * @return The registry containing all {@link Entity} for the specified category
	 */
	public static <U extends Entity> Registry<U> of(String type)
	{
		type = StringUtils.toLowerCase(type);
		registries.computeIfAbsent(type, (t) -> { return new Registry<>(t); });
		return (Registry<U>) registries.get(type);
	}
	
	/**
	 * Checks if the registry of the given entity category exists.
	 * @param type The entity category (should be or will be converted to lower case)
	 * @return true if the registry of the given entity category exists
	 */
	public static boolean has(String type)
	{
		type = StringUtils.toLowerCase(type);
		return registries.containsKey(type);
	}
	
	/**
	 * Adds the specified entity to its matching registry {@link Entity#category()}.
	 * @param <U> the entity category
	 * @param entity the entity
	 * @return the entity
	 */
	public static <U extends Entity> U add(U entity)
	{
		if( entity == null ) return null;
		return Registry.of(entity.category()).put(entity);
	}
	
	/**
	 * Returns an iterator over all registries
	 * @return a registry iterator
	 */
	public static Iterable<Registry<? extends Entity>> all()
	{
		return Collections.unmodifiableCollection(registries.values());
	}
	
	// ===============================
	
	/**
	 * The onAdd event callback
	 */
	private Callback<Entity, Registry<T>> onAdd = new Callback<>(this);
	
	/**
	 * Event callback called every time an entity is added to this registry.
	 * You should {@link Callback#then(aeonics.util.Functions.BiConsumer)} this event handler to subscribe to events.
	 * @return the onAdd event handler
	 */
	public Callback<Entity, Registry<T>> onAdd() { return onAdd; }
	
	/**
	 * The onRemove event callback
	 */
	private Callback<Entity, Registry<T>> onRemove = new Callback<>(this);
	
	/**
	 * Event callback called every time an entity is removed from this registry.
	 * You should {@link Callback#then(aeonics.util.Functions.BiConsumer)} this event handler to subscribe to events.
	 * @return the onRemove event handler
	 */
	public Callback<Entity, Registry<T>> onRemove() { return onRemove; }
	
	/**
	 * private constructor
	 * @param category the registry category
	 */
	private Registry(String category) { this.category = StringUtils.toLowerCase(category); }
	
	/**
	 * This registry's category
	 */
	private String category = null;
	/**
	 * Returns the registry category.
	 * @return the registry category
	 */
	public String category() { return category; }
	
	/**
	 * Holds all the entities in this registry category.
	 */
	private Map<String, T> entities = new ConcurrentHashMap<>();
	
	/**
	 * Implements the lookup rule shared by {@link #get(String)}, {@link #contains(String)} and {@link #remove(String)}
	 * (see {@link #get(String)}).
	 * @param id the entity id or name
	 * @return the matching entity or null if no such entity is found
	 */
	private T find(String id)
	{
		if( id == null || id.isBlank() ) return null;
		T entity = entities.get(id);
		if( entity != null ) return entity;
		if( StringUtils.isId(id) ) return null;
		
		for( T e : entities.values() )
			if( e != null && id.equalsIgnoreCase(e.name()) )
				return e;
		return null;
	}
	
	/**
	 * Checks whether the specified entity exists in this registry, by id or by name (see {@link #get(String)}).
	 * @param id the entity id or name
	 * @return true if the entity is found, false otherwise
	 */
	public boolean contains(String id)
	{
		return find(id) != null;
	}
	
	/**
	 * Fetches the entity based on its id or `name` property.
	 * <ul>
	 * <li>An exact id wins, this is a very cheap lookup.</li>
	 * <li>A string of the entity id form ({@link StringUtils#isId(String)}) is looked up by id only: a missing id finds
	 * nothing, even when an entity carries it as its name.</li>
	 * <li>Any other string is looked up by name, case insensitively, which is much slower. When several entities
	 * carry that name, one of them is returned, which one is not specified.</li>
	 * </ul>
	 * @param <U> the entity type
	 * @param id the entity id or name
	 * @return the matching entity or null if no such entity is found
	 */
	public <U extends T> U get(String id)
	{
		return (U) find(id);
	}
	
	/**
	 * Fetches the first entity that matches the specified criteria.
	 * @param <U> the entity type
	 * @param comparator the matching criteria
	 * @return the matching entity or null if no such entity is found
	 */
	public <U extends T> U get(Predicate<T> comparator)
	{
		if( comparator == null ) return null;
		for( T entity : entities.values() )
			if( entity != null && comparator.test(entity) )
				return (U) entity;
		return null;
	}
	
	/**
	 * Adds the specified entity into this registry. The {@link Entity#category()} should match this registry's category.
	 * If an existing entity is already registered with the same id, it is replaced with the one provided, and leaves
	 * the registry as a removed entity does: the removal events fire and it is closed when {@link Closeable}.
	 * 
	 * <p>Note that internal entities cannot be replaced. If you need to replace an internal entity, remove its internal flag first.</p>
	 * @param <U> the entity type
	 * @param entity the entity
	 * @return the entity
	 * @throws IllegalArgumentException if the entity is null or if the category does not match
	 */
	public <U extends T> U put(U entity)
	{
		if( entity == null ) throw new IllegalArgumentException("Cannot register a null entity");
		if( !entity.category().equals(category()) ) throw new IllegalArgumentException("Entity category mismatch");
		if( entities.containsKey(entity.id()) )
		{
			Entity e = entities.get(entity.id());
			if( e != null && e.internal() ) throw new IllegalArgumentException("Cannot replace an internal entity");
		}
		T replaced = entities.put(entity.id(), entity);
		if( replaced != null && replaced != entity ) departed(replaced);
		onAdd().trigger(entity);
		return entity;
	}
	
	/**
	 * Moves a registered entity from its previous id to its current one, after its id changed.
	 * Nothing happens when the entity is not registered under the previous id.
	 * @param previous the previous id of the entity
	 * @param entity the entity, holding its new id
	 * @throws IllegalArgumentException if the new id is null, blank or held by another registered entity
	 */
	void rekey(String previous, Entity entity)
	{
		if( entities.get(previous) != entity ) return;
		String id = entity.id();
		if( id == null || id.isBlank() ) throw new IllegalArgumentException("Invalid entity id");
		if( entities.putIfAbsent(id, (T) entity) != null ) throw new IllegalArgumentException("Another entity is registered with the id " + id);
		// removed meanwhile: the entity stays removed
		if( !entities.remove(previous, entity) ) entities.remove(id, entity);
	}
	
	/**
	 * Removes the specified entity.
	 * If the entity is {@link Closeable}, it is closed.
	 * 
	 * <p>Note that internal entities cannot be removed. If you need to remove an internal entity, remove its internal flag first.</p>
	 * @param <U> the entity type
	 * @param entity the entity id
	 * @return the removed entity or null if no entity was found
	 */
	public <U extends T> U remove(Entity entity)
	{
		if( entity != null )
			return remove(entity.id());
		else
			return null;
	}
	
	/**
	 * Removes the specified entity, found by id or by name (see {@link #get(String)}): the entity removed is the one
	 * {@link #get(String)} returns, or none.
	 * If the entity is {@link Closeable}, it is closed.
	 * 
	 * <p>Note that internal entities cannot be removed. If you need to remove an internal entity, remove its internal flag first.</p>
	 * @param <U> the entity type
	 * @param id the entity id or name
	 * @return the removed entity or null if no entity was found or it is internal
	 */
	public <U extends T> U remove(String id)
	{
		T entity = find(id);
		if( entity == null || entity.internal() ) return null;
		if( !entities.remove(entity.id(), entity) ) return null;
		departed(entity);
		return (U) entity;
	}
	
	/**
	 * Removes the first entity matching the specified criteria.
	 * If the entity is {@link Closeable}, it is closed.
	 * 
	 * <p>Note that internal entities cannot be removed. If you need to remove an internal entity, remove its internal flag first.</p>
	 * @param <U> the entity type
	 * @param comparator the matching criteria
	 * @return the removed entity or null if no entity was found
	 */
	public <U extends T> U remove(Predicate<T> comparator)
	{
		if( comparator == null ) return null;
		for( T entity : entities.values() )
		{
			if( entity != null && !entity.internal() && comparator.test(entity) )
			{
				entities.remove(entity.id(), entity);
				departed(entity);
				return (U) entity;
			}
		}
		return null;
	}
	
	/**
	 * Removes all entities from this registry.
	 * If the entity is {@link Closeable}, it is closed. 
	 */
	public void clear() { clear((e) -> true); }
	
	/**
	 * Removes all entities from this registry matching the specified criteria.
	 * If the entity is {@link Closeable}, it is closed.
	 * 
	 * <p>Note that internal entities cannot be removed. If you need to remove an internal entity, remove its internal flag first.</p>
	 * @param comparator the matching criteria
	 */
	public void clear(Predicate<T> comparator)
	{
		if( comparator == null ) return;
		Iterator<T> values = entities.values().iterator();
		while( values.hasNext() )
		{
			T entity = values.next();
			if( entity == null || entity.internal() ) continue;
			if( comparator.test(entity) )
			{
				values.remove();
				departed(entity);
			}
		}
	}
	
	/**
	 * Lets an entity leave the registry, removed or replaced: the removal event of the registry and the one of the
	 * entity fire, then the entity is closed when it is {@link Closeable}
	 * @param entity the entity
	 */
	private void departed(T entity)
	{
		onRemove().trigger(entity);
		entity.onRemove().trigger();
		if( entity instanceof Closeable )
		{
			try { ((Closeable) entity).close(); }
			catch(Exception e) { /* ignore */ }
		}
	}
	
	/**
	 * Returns the number of entities in this registry.
	 * @return the number of entities in this registry
	 */
	public int size() { return entities.size(); }
	
	/**
	 * Returns an iterator over all entities registered in this registry
	 * @return an entity iterator
	 */
	public Iterator<T> iterator()
	{
		return entities.values().iterator();
	}
	
	/**
	 * Returns a subset of the entities present in this registry based on the specified filter function
	 * @param filter the filter function
	 * @return all entities that match the given filter
	 */
	public Collection<T> filter(Predicate<T> filter)
	{
		return entities.values().stream()
            .filter(filter)
            .collect(Collectors.toList());
	}
	
	public Data export()
	{
		Data d = Data.list();
		for( Entity e : entities.values() )
			d.add(e.export());
		return d;
	}
}
