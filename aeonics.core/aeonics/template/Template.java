package aeonics.template;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.entity.Registry;
import aeonics.manager.Config;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.util.Callback;
import aeonics.util.Documented;
import aeonics.util.Functions.BiConsumer;
import aeonics.util.Snapshotable.SnapshotMode;
import aeonics.util.StringUtils;
import aeonics.util.Tuples.Tuple;

/**
 * A Template is used to document and create an {@link Entity} from user input.
 * It contains the definition of the expected initialization parameters and other entity-related information.
 * <p>You must provide a {@link #creator(Supplier)} to provide new instances.</p>
 * @param <T> the entity type
 * @see Parameter
 * @see Relationship
 */
@SuppressWarnings("unchecked")
public class Template<T extends Entity> implements Documented
{
	/**
	 * Performs an unsafe cast to the specified subtype.
	 * <p>This method is useful when using the chained method flow with templates:</p>
	 * <pre>
	 * new Item().template() // &lt;-- returns a generic Template
	 *     .&lt;SubTemplate&gt;cast() // &lt;-- unsafe cast
	 *     .foo();
	 * </pre>
	 * @param <X> the return type
	 * @return this
	 */
	public <X extends Template<?>> X cast() { return (X) this; }
	
	/**
	 * The custom instance creator
	 */
	private Supplier<? extends T> creator = null;
	
	/**
	 * Returns the custom instance creator
	 * @return the custom instance creator
	 */
	private Supplier<? extends T> creator() { return creator; }
	
	/**
	 * Sets the custom instance creator that provides new instance of the target entity.
	 * The returned objects must be instances of the {@link #target()} entity type.
	 * <p>This method should not attempt to initialize the instance, if specific initialization is required, you
	 * should provide a {@link #onCreate(BiConsumer)} and a {@link #onUpdate(BiConsumer)} to account for parameters
	 * provided by the user.</p>
	 * @param <U> the template type
	 * @param creator the custom initializer
	 * @return this
	 */
	public <U extends Template<T>> U creator(Supplier<? extends T> creator) { this.creator = creator; return (U) this; }
	
	/**
	 * The list of parameters
	 */
	private Map<String, Parameter> parameters = new HashMap<>();
	
	/**
	 * Returns a read-only collection of parameters of this template
	 * @return
	 */
	public Collection<Parameter> parameters() { return Collections.unmodifiableCollection(parameters.values()); }
	
	/**
	 * Adds a parameter that the target entity expects.
	 * @param <U> the template type
	 * @param parameter the parameter definition
	 * @return this
	 */
	public <U extends Template<T>> U add(Parameter parameter) { parameters.put(parameter.name(), parameter); return (U) this; }
	
	/**
	 * Removes a parameter that the target entity expects.
	 * @param <U> the template type
	 * @param parameter the parameter name
	 * @return this
	 */
	public <U extends Template<T>> U removeParameter(String parameter) { parameters.remove(parameter); return (U) this; }
	
	/**
	 * Removes all parameters that the target entity expects.
	 * @param <U> the template type
	 * @return this
	 */
	public <U extends Template<T>> U clearParameters() { parameters.clear(); return (U) this; }
	
	/**
	 * The list of related configuration parameters that the target entity needs to watch 
	 */
	private List<String> configs = new ArrayList<>();
	
	/**
	 * Creates and registers the specified configuration parameter.
	 * <p>The configuration parameter registration will be bound to the {@link #type()} of the target entity.</p>
	 * @param <U> the template type
	 * @param config the parameter definition
	 * @return this
	 */
	public <U extends Template<T>> U config(Parameter config)
	{
		Manager.of(Config.class).declare(type(), config);
		return config(type(), config.name());
	}
	
	/**
	 * Creates and registers the specified configuration parameter.
	 * <p>The configuration parameter registration will be bound to the specified type regardless of the target entity type.</p>
	 * @param <U> the template type
	 * @param type the parameter category
	 * @param config the parameter definition
	 * @return this
	 */
	public <U extends Template<T>> U config(Class<?> type, Parameter config)
	{
		Manager.of(Config.class).declare(type, config);
		return config(type, config.name());
	}
	
	/**
	 * Registers the specified existing configuration parameter.
	 * @param <U> the template type
	 * @param type the parameter category
	 * @param name the parameter name
	 * @return this
	 */
	public <U extends Template<T>> U config(Class<?> type, String name)
	{
		this.configs.add(Config.implodeName(type, name));
		return (U) this;
	}
	
	/**
	 * Registers the specified existing configuration parameter.
	 * @param <U> the template type
	 * @param type the parameter category
	 * @param name the parameter name
	 * @return this
	 */
	public <U extends Template<T>> U config(String type, String name)
	{
		this.configs.add(Config.implodeName(type, name));
		return (U) this;
	}
	
	/**
	 * Registers the specified existing configuration parameter.
	 * @param <U> the template type
	 * @param name the parameter name
	 * @return this
	 */
	public <U extends Template<T>> U config(String name)
	{
		this.configs.add(Config.implodeName(Config.explodeName(name)));
		return (U) this;
	}
	
	/**
	 * The list of relationships
	 */
	private Map<String, Relationship> relationships = new HashMap<>();
	
	/**
	 * Returns a read-only collection of relationships of this template
	 * @return the relationships of this template
	 */
	public Collection<Relationship> relationships() { return Collections.unmodifiableCollection(relationships.values()); }
	
	/**
	 * Adds a relationship for the target entity
	 * @param <U> the template type
	 * @param relationship the relationship definition
	 * @return this
	 */
	public <U extends Template<T>> U add(Relationship relationship) { relationships.put(relationship.name(), relationship); return (U) this; }
	
	/**
	 * Removes a relationship for the target entity
	 * @param <U> the template type
	 * @param relationship the relationship name
	 * @return this
	 */
	public <U extends Template<T>> U removeRelationship(String relationship) { relationships.remove(relationship); return (U) this; }
	
	/**
	 * The target entity implementation
	 */
	private Class<? extends T> target;
	
	/**
	 * Returns the target entity implementation
	 * @return the target entity implementation
	 */
	public Class<? extends T> target() { return target; }
	
	/**
	 * Sets the target entity implementation
	 * @param <U> the template type
	 * @param value the target entity implementation
	 * @return this
	 */
	public <U extends Template<T>> U target(Class<? extends T> value) { target = value; return (U) this; }
	
	/**
	 * The target entity category
	 */
	private String category;
	
	/**
	 * Returns the target entity category
	 * The entity category is always lower case.
	 * @return the target entity category
	 */
	public String category() { return category; }
	
	/**
	 * Sets the target entity category
	 * The entity category is always lower case.
	 * @param <U> the template type
	 * @param value the target entity category
	 * @return this
	 */
	public <U extends Template<T>> U category(String value) { category = StringUtils.toLowerCase(value); return (U) this; }
	
	/**
	 * Sets the target entity category
	 * The entity category is always lower case.
	 * @param <U> the template type
	 * @param value the target entity category
	 * @return this
	 */
	public <U extends Template<T>> U category(Class<? extends Item<? super T>> value) { category = StringUtils.toLowerCase(value); return (U) this; }
	
	/**
	 * The target entity type
	 */
	private Class<? extends Item<? super T>> type = null;
	
	/**
	 * Returns the target entity type
	 * The entity type is always lower case.
	 * @return the target entity type
	 */
	public Class<? extends Item<? super T>> type() { return type; }
	
	/**
	 * Sets the target entity type
	 * The entity type is always lower case.
	 * @param <U> the template type
	 * @param value the target entity type
	 * @return this
	 */
	public <U extends Template<T>> U type(Class<? extends Item<? super T>> value) { type = value; return (U) this; }
	
	/**
	 * Creates a new template for the specified target entity in the specified category
	 * and registers it in the {@link Factory}.
	 *
	 * <p>A template is keyed by its {@link #type()}, never by its {@link #target()}, so
	 * constructing another template with the same category and type replaces this one.
	 * That is how an implementation is transparently substituted: entities and their
	 * snapshots record the type, so data captured before the substitution restores into
	 * the new target.</p>
	 *
	 * <p>Two entities that are not interchangeable must therefore never share a type,
	 * or a restore hands back whichever template was registered last.</p>
	 *
	 * <p>You should only use this constructor if the target is a substitute for the specified type.</p>
	 * @param target the target entity type. It is the entity instance to create. It must match the {@link #creator(Supplier)} and be the same as (or a subtype of) the type parameter.
	 * @param type the entity supertype. It is the desired entity type as registered in the Factory. See {@link Factory#get(String)}.
	 * @param category the entity category. It is the entity category as registered in the Factory and Registry. See {@link Factory#of(String)} and {@link Registry#of(String)}.
	 */
	public Template(Class<? extends T> target, Class<? extends Item<? super T>> type, Class<? extends Item<? super T>> category)
	{
		this.target = Objects.requireNonNull(target);
		this.type = type;
		this.category = StringUtils.toLowerCase(category);
		Factory.add(this);
	}
	
	/**
	 * Returns the target entity name which is the {@link StringUtils#toLowerCase(Class)} of the target class.
	 * @see #target()
	 * @return the target entity name
	 */
	public String name() { return StringUtils.toLowerCase(target()); }
	
	/**
	 * The target entity summary
	 */
	private String summary = "";
	
	/**
	 * Returns the target entity summary
	 * @return the target entity summary
	 */
	public String summary() { return summary; }
	
	/**
	 * Sets the target entity summary
	 * @param <U> the template type
	 * @param value the summary
	 * @return this
	 */
	public <U extends Template<T>> U summary(String value) { summary = value; return (U) this; }
	
	/**
	 * The target entity description
	 */
	private String description = "";
	
	/**
	 * Returns the target entity description
	 * @return the target entity description
	 */
	public String description() { return description; }
	
	/**
	 * Sets the target entity description
	 * @param <U> the template type
	 * @param value the description
	 * @return this
	 */
	public <U extends Template<T>> U description(String value) { description = value; return (U) this; }
	
	/**
	 * Whether or not parameter validation is enforced
	 */
	private boolean enforceParameterValidation = true;
	
	/**
	 * Returns whether or not parameter validation is enforced
	 * @return whether or not parameter validation is enforced
	 */
	public boolean enforceParameterValidation() { return enforceParameterValidation; }
	
	/**
	 * Sets whether or not parameter validation is enforced
	 * @param <U> the template type
	 * @param value whether or not parameter validation is enforced
	 * @return this
	 */
	public <U extends Template<T>> U enforceParameterValidation(boolean value) { enforceParameterValidation = value; return (U) this; }
	
	/**
	 * The checks run before an entity is created or updated
	 */
	private List<BiConsumer<Data, T>> onValidate = new ArrayList<>();
	
	/**
	 * Adds a check that runs before an entity is created or updated by this template, before anything is applied or
	 * registered. The check receives the input data and the existing entity: on update, the entity to modify; on
	 * creation, the registered entity of the same id that the new one replaces, or null. A check that throws refuses
	 * the change, which leaves the registry and the entity untouched. A check may also normalise the input, for
	 * instance trim a value, before it is applied.
	 * <p>The checks and the change are exclusive per category: no other creation or update of the same category
	 * through a template runs in between, so a check that compares with the other entities of the category, such as a
	 * unique name, holds. A change made directly on an entity or the registry bypasses the checks.</p>
	 * <p>Unlike {@link #onCreate(BiConsumer)} and {@link #onUpdate(BiConsumer)}, which run once the change is done
	 * and only log their failures, this is where an entity states the rules a change must follow.</p>
	 * @param <U> the template type
	 * @param check the check, throwing to refuse the change
	 * @return this
	 */
	public <U extends Template<T>> U onValidate(BiConsumer<Data, T> check) { if( check != null ) onValidate.add(check); return (U) this; }
	
	/**
	 * Runs the checks that must pass before a change
	 * @param data the input data
	 * @param existing the existing entity, may be null
	 * @throws IllegalArgumentException if a check refuses the change
	 */
	private void validate(Data data, T existing)
	{
		for( BiConsumer<Data, T> check : onValidate )
		{
			try { check.accept(data, existing); }
			catch(RuntimeException e) { throw e; }
			catch(Exception e) { throw new IllegalArgumentException(e.getMessage(), e); }
		}
	}
	
	/**
	 * A temporary variable used to feed the onCreate and onUpdate callback target
	 */
	private ThreadLocal<T> current = new ThreadLocal<>();
	
	/**
	 * The callback for newly created entities
	 */
	private Callback<Data, T> onCreate = new Callback<>(() -> current.get());
	
	/**
	 * Sets a generic callback handler that will be called for every instance created by this template. 
	 * @param <U> the template type
	 * @param handler the generic handler
	 * @return this
	 */
	public <U extends Template<T>> U onCreate(BiConsumer<Data, T> handler) { this.onCreate.then(handler); return (U) this; }
	
	/**
	 * Creates a new entity instance and sets the basic properties and relationships.
	 * If a custom builder is set, it is then called.
	 * @return an instance of the target entity
	 * @throws IllegalArgumentException if a check refuses the creation
	 * @throws RuntimeException if an error happens during initialization
	 */
	public T create() { return create(null); }
	
	/**
	 * Creates a new entity instance and sets the basic properties and relationships.
	 * If a custom builder is set, it is then called.
	 *
	 * <p>The instance takes the <code>id</code> of the input data, or a generated one when
	 * absent, and its <code>name</code>, or <code>&lt;target class&gt;-&lt;id&gt;</code> when
	 * absent. The name is a property of the entity, not a {@link Parameter}. The instance
	 * takes the {@link #category()} and {@link #type()} of this template regardless of the
	 * target implementation, and is added to the {@link Registry} before the creation
	 * callbacks run.</p>
	 *
	 * <p>When the data carries a <code>mode</code>, <code>category</code> or
	 * <code>type</code>, as snapshot and export data do, each is required to match this
	 * template, so a payload can never be restored by the wrong one.</p>
	 *
	 * <p>A creation creates: an <code>id</code> already registered in the category is refused, an existing
	 * entity is changed with {@link #update(Data, Entity)}.</p>
	 * @param data the user input data
	 * @return an instance of the target entity
	 * @throws IllegalArgumentException if the input is refused: an invalid value, an id already registered, or a
	 * check that refuses it
	 * @throws RuntimeException if an error happens during initialization
	 */
	public T create(Data data)
	{
		if( data == null ) data = Data.map();
		
		if( data.containsKey("mode") && SnapshotMode.FULL != SnapshotMode.valueOf(data.asString("mode")) )
			throw new IllegalArgumentException("Incompatible snapshot mode");
		
		if( data.containsKey("category") && !category().equals(data.asString("category")) )
			throw new IllegalArgumentException("Entity category mismatch");
		
		if( data.containsKey("type") && !StringUtils.toLowerCase(type()).equals(data.asString("type")) )
			throw new IllegalArgumentException("Entity type mismatch");
		
		// the checks and the registration are exclusive per category, so that a check sees every registered entity
		T instance;
		synchronized( Registry.of(category()) ) { instance = build(data); }
		
		// the configuration watches call the entity at once, so they are set outside the lock
		if( Manager.of(Config.class) != null )
		{
			Config configManager = Manager.of(Config.class);
			for( String config : configs )
				configManager.watch(config, instance::config);
		}
		
		triggerCallbacks(onCreate, instance.onCreate(), data, instance);
		return instance;
	}
	
	/**
	 * Checks the input, then builds and registers the new instance
	 * @param data the user input data
	 * @return the registered instance
	 * @throws RuntimeException if the input is refused or an error happens during initialization
	 */
	private T build(Data data)
	{
		String id = data.asString("id");
		if( !id.isBlank() && Registry.<T>of(category()).get((T e) -> id.equals(e.id())) != null )
			throw new IllegalArgumentException("An entity with the id " + id + " already exists");
		if( !onValidate.isEmpty() ) validate(data, null);
		
		// a creation reads every parameter and relationship: an absent parameter takes its default, an absent relationship has no link
		Map<Parameter, Data> values = readParameters(section(data, "parameters"), true);
		Map<Relationship, Data> links = readRelationships(section(data, "relationships"), true);
		
		Supplier<? extends T> creator = creator();
		if( creator == null )
			throw new RuntimeException("No creator defined for this template");
		T instance = creator.get();
		
		if( !target().isInstance(instance) )
			throw new RuntimeException("Entity instance does not match the target type");
		
		boolean internal = instance.internal();
		if( data.containsKey("internal") ) internal = data.asBool("internal");
		
		instance.initialize(category(), StringUtils.toLowerCase(type()), data.asString("id"), internal);
		if( !instance.category().equals(category()) )
			throw new RuntimeException("Entity category mismatch: " + instance.category() + " <> " + category());
		if( !instance.type().equals(StringUtils.toLowerCase(type())) )
			throw new RuntimeException("Entity type mismatch: " + instance.type() + " <> " + type());
		
		if( !data.containsKey("name") )
			instance.name(StringUtils.toLowerCase(target()) + "-" + instance.id());
		else
			instance.name(data.asString("name"));
		
		for( Relationship r : relationships.values() )
			instance.defineRelation(r);
		apply(instance, values, links);
		
		// force the instance in the registry
		Registry.add(instance);
		return instance;
	}
	
	/**
	 * The callback for updated entities
	 */
	private Callback<Data, T> onUpdate = new Callback<>(() -> current.get());
	
	/**
	 * Sets a generic callback handler that will be called for every instance updated by this template. 
	 * @param <U> the template type
	 * @param handler the generic handler
	 * @return this
	 */
	public <U extends Template<T>> U onUpdate(BiConsumer<Data, T> handler) { this.onUpdate.then(handler); return (U) this; }
	
	/**
	 * Checks the input, then applies it to the instance
	 * @param data the new user input data
	 * @param instance the existing instance to modify
	 * @throws IllegalArgumentException if the input is refused: an invalid value, or a check that refuses it
	 */
	private void change(Data data, T instance)
	{
		validate(data, instance);
		
		// an update reads only the parameters and relationships present in the input
		Map<Parameter, Data> values = readParameters(section(data, "parameters"), false);
		Map<Relationship, Data> links = readRelationships(section(data, "relationships"), false);
		
		if( data.containsKey("name") )
			instance.name(data.asString("name"));
		apply(instance, values, links);
	}
	
	/**
	 * Returns a section of the input data, such as its parameters or relationships
	 * @param data the input data
	 * @param key the section name
	 * @return the section, an empty map when absent or null
	 * @throws IllegalArgumentException if the section is not a map
	 */
	private static Data section(Data data, String key)
	{
		Data section = data.containsKey(key) && !data.isNull(key) ? data.get(key) : Data.map();
		if( !section.isMap() )
			throw new IllegalArgumentException("Invalid entity " + key);
		return section;
	}
	
	/**
	 * Decodes and validates the parameter values of the input
	 * @param given the parameters section of the input
	 * @param all true to read every parameter of this template, an absent one taking its default value; false to read
	 * only the parameters present in the input
	 * @return the decoded values, by parameter
	 * @throws IllegalArgumentException if a value is invalid
	 */
	private Map<Parameter, Data> readParameters(Data given, boolean all)
	{
		Map<Parameter, Data> values = new LinkedHashMap<>();
		for( Parameter p : parameters.values() )
		{
			if( !all && !given.containsKey(p.name()) ) continue;
			
			Data value = p.decode(given.get(p.name()));
			if( enforceParameterValidation() && !p.validate(value) )
				throw new IllegalArgumentException("Invalid value for parameter " + p.name());
			
			values.put(p, value);
		}
		return values;
	}
	
	/**
	 * Checks the relationship counts of the input and decodes and validates the parameters of each link, in place
	 * @param given the relationships section of the input
	 * @param all true to read every relationship of this template, an absent one having no link; false to read only
	 * the relationships present in the input
	 * @return the links, as a list by relationship
	 * @throws IllegalArgumentException if a count or a link parameter is invalid
	 */
	private Map<Relationship, Data> readRelationships(Data given, boolean all)
	{
		Map<Relationship, Data> links = new LinkedHashMap<>();
		for( Relationship r : relationships.values() )
		{
			if( !all && !given.containsKey(r.name()) ) continue;
			
			Data rels = given.containsKey(r.name()) ? given.get(r.name()) : Data.list();
			if( !rels.isList() ) rels = Data.list().add(rels);
			
			if( (r.min() > 0 && rels.size() < r.min()) || (r.max() > 0 && rels.size() > r.max()) )
				throw new IllegalArgumentException("Invalid count for relationship " + r.name());
			
			for( Data link : rels )
			{
				for( Parameter p : r.parameters().values() )
				{
					Data value = link.get(p.name());
					Data decoded = p.decode(value);
					if( enforceParameterValidation() && !p.validate(decoded) )
						throw new IllegalArgumentException("Invalid value for parameter " + p.name() + " of relationship " + r.name());
					if( decoded != value ) link.put(p.name(), decoded);
				}
			}
			
			links.put(r, rels);
		}
		return links;
	}
	
	/**
	 * Applies validated values to an entity: each parameter value is set, and each relationship is replaced by its links
	 * @param instance the entity
	 * @param values the parameter values
	 * @param links the links, as a list by relationship
	 */
	private static void apply(Entity instance, Map<Parameter, Data> values, Map<Relationship, Data> links)
	{
		for( Map.Entry<Parameter, Data> value : values.entrySet() )
		{
			Tuple<Data, Parameter> t = instance.parameters().get(value.getKey().name());
			if( t == null ) instance.parameters().put(value.getKey().name(), Tuple.of(value.getValue(), value.getKey()));
			else t.a = value.getValue();
		}
		
		for( Map.Entry<Relationship, Data> link : links.entrySet() )
		{
			instance.clearRelation(link.getKey().name());
			for( Data one : link.getValue() )
				instance.addUncheckedRelation(link.getKey().name(), one.asString("id"), one);
		}
	}
	
	/**
	 * Runs the callbacks of a creation or an update: the one of this template, whose failure is logged, then the one
	 * of the entity
	 * @param generic the callback of this template
	 * @param own the callback of the entity
	 * @param data the input data
	 * @param instance the entity
	 */
	private void triggerCallbacks(Callback<Data, T> generic, Callback<Data, Entity> own, Data data, T instance)
	{
		// set the temporary instance for the callback, and restore the previous one after (nested calls)
		T previous = current.get();
		current.set(instance);
		
		try { generic.trigger(data); }
		catch(Exception e) { Manager.of(Logger.class).warning(Template.class, e); }
		finally
		{
			if( previous == null ) current.remove();
			else current.set(previous);
		}
		
		own.trigger(data);
	}
	
	/**
	 * Updates an existing entity given new parameters. By default, all parameter values and relationships are updated.
	 * Although, the entity might need to be notified about the change if necessary.
	 * If a custom modifier is set, it is called after updating the parameters and relationships.
	 * If the entity cannot be updated, override this method and throw an exception instead.
	 *
	 * <p>Only the keys present in the input are considered: a parameter that is absent keeps its
	 * current value, while a relationship that is present replaces the whole set of relations of
	 * that name. The identity is never modified, so an <code>id</code>, <code>category</code>,
	 * <code>type</code> or <code>internal</code> entry is ignored rather than refused.</p>
	 *
	 * <p>The whole input is validated before anything is applied, so an update that throws leaves
	 * the entity untouched.</p>
	 * @param data the new user input data
	 * @param instance the existing instance to modify
	 * @return the modified instance
	 * @throws IllegalArgumentException if the input is refused: an invalid value, or a check that refuses it
	 * @throws RuntimeException if an error happens during the update
	 */
	public T update(Data data, T instance)
	{
		if( data == null || !data.isMap() || data.isEmpty() || instance == null ) return instance;

		// the checks and the change are exclusive per category, so that a check sees every other entity as it is,
		// and the input is read once the checks have normalised it
		synchronized( Registry.of(category()) ) { change(data, instance); }

		triggerCallbacks(onUpdate, instance.onUpdate(), data, instance);
		return instance;
	}

	@Override
	public Data export()
	{
		Data p = Data.map();
		for( Parameter x : parameters.values() ) p.put(x.name(), x.export());
		
		Data r = Data.map();
		for( Relationship x : relationships.values() ) r.put(x.name(), x.export());
		
		Data c = Data.map();
		for( String x : configs )
		{
			Tuple<String, String> name = Config.explodeName(x);
			Parameter definition = Manager.of(Config.class).definition(name.a, name.b); 
			c.put(x, definition == null ? null : definition.export());
		}
		
		return Documented.super.export()
			.put("type_plugin", type().getModule().getName())
			.put("target_plugin", target().getModule().getName())
			.put("parameters", p)
			.put("relations", r)
			.put("configs", c)
			.put("category", category())
			.put("type", StringUtils.toLowerCase(type()))
			.put("target", StringUtils.toLowerCase(target()))
			.put("enforceParameterValidation", enforceParameterValidation());
	}
}
