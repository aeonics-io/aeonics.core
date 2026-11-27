package aeonics.template;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.manager.Config;
import aeonics.manager.Logger;
import aeonics.manager.Manager;
import aeonics.manager.Translator;
import aeonics.util.Documented;
import aeonics.util.Exportable;
import aeonics.util.Functions.Predicate;
import aeonics.util.Functions.Supplier;
import aeonics.util.Internal;
import aeonics.util.Json;
import aeonics.util.StringUtils;

/**
 * This class represents an initialization parameter for an {@link Entity}. 
 * It is used by the corresponding {@link Template} to create and populate new instances of the entity.
 */
@SuppressWarnings("unchecked")
public class Parameter implements Documented
{
	/**
	 * Creates a new parameter
	 * @param name the parameter name
	 * @throws IllegalArgumentException if the name is null or blank.
	 */
	public Parameter(String name)
	{
		if( name == null || name.isBlank() ) throw new IllegalArgumentException("Parameter name is mandatory");
		this.name = name;
	}
	
	/**
	 * The parameter name
	 */
	private String name;
	/**
	 * Returns the parameter name
	 * @return the parameter name
	 */
	public String name() { return name; }
	
	/**
	 * The parameter summary
	 */
	private String summary = "";
	/**
	 * Returns the parameter summary
	 * @return the parameter summary
	 */
	public String summary() { return summary; }
	/**
	 * Sets the parameter summary
	 * @param <P> this parameter type
	 * @param value the summary
	 * @return this
	 */
	public <P extends Parameter> P summary(String value) { summary = value; return (P)this; }
	
	/**
	 * The parameter expected format
	 */
	private String format = Parameter.Format.TEXT;
	/**
	 * Returns the parameter expected format.
	 * The parameter format is just an indication on how the parameter should be formatted and/or displayed to the user.
	 * There is no automatic {@link #rule()} that match the format, you should set both. 
	 * @return the parameter expected format
	 */
	public String format() { return format; }
	/**
	 * Sets the parameter expected format.
	 * The parameter format is just an indication on how the parameter should be formatted and/or displayed to the user.
	 * There is no automatic {@link #rule()} that match the format, you should set both. 
	 * @param <P> this parameter type
	 * @param value the expected format
	 * @return this
	 */
	public <P extends Parameter> P format(String value) { format = value; return (P)this; }
	
	/**
	 * The parameter description
	 */
	private String description = "";
	/**
	 * Returns the parameter description
	 * @return the parameter description
	 */
	public String description() { return description; }
	/**
	 * Sets the parameter description
	 * @param <P> this parameter type
	 * @param value the description
	 * @return this
	 */
	public <P extends Parameter> P description(String value) { description = value; return (P)this; }
	
	/**
	 * Whether or not this parameter is declared bindable
	 */
	private boolean bindable = false;
	/**
	 * Returns whether or not this parameter is bindable: declared so, and not of a secret-like format
	 * ({@link Format#PASSWORD} or {@link Format#OPAQUE}), which never binds.
	 * @return whether or not this parameter is bindable
	 * @see #bindable(boolean)
	 */
	public boolean bindable() { return bindable && !Format.PASSWORD.equals(format) && !Format.OPAQUE.equals(format); }
	/**
	 * Sets whether or not this parameter is bindable. A parameter is not bindable unless declared so: its value is
	 * read as written.
	 * <p>The value of a bindable parameter may contain <code>${...}</code> constructs that are substituted when it is
	 * read: in a text, or in each text held by a map or a list (the keys are left as they are).</p>
	 * <ul>
	 * <li><code>${context:name}</code>: the property of the context, empty when the context does not hold it;</li>
	 * <li><code>${config:type:name}</code>: the value of a declared configuration parameter that is written to
	 * snapshots ({@link #snapshotable()}) and is not bindable itself. A parameter that was never declared, is not
	 * snapshotable or is bindable is left as written;</li>
	 * <li><code>${translate:key|arg|...}</code>, or <code>${translate:xx:key|arg|...}</code> for the two letter
	 * language <code>xx</code>: the translation of the key, in the current language without a language prefix,
	 * each <code>{}</code> of it replaced by the next argument.</li>
	 * </ul>
	 * <p>Any other construct is left as written.</p>
	 * <p>A parameter of a secret-like format ({@link Format#PASSWORD} or {@link Format#OPAQUE}) never binds, even
	 * when declared bindable.</p>
	 * @param <P> this parameter type
	 * @param value whether or not to perform binding at runtime
	 * @return this
	 */
	public <P extends Parameter> P bindable(boolean value) { bindable = value; return (P)this; }
	
	/**
	 * Whether or not the value of this parameter is written to snapshots
	 */
	private boolean snapshotable = true;
	/**
	 * Returns whether or not the value of this parameter is written to snapshots.
	 * @return whether or not the value of this parameter is written to snapshots
	 * @see #snapshotable(boolean)
	 */
	public boolean snapshotable() { return snapshotable; }
	/**
	 * Sets whether or not the value of this parameter is written to snapshots.
	 * <p>This applies to configuration parameters declared in the {@link Config} manager: a value that is not
	 * snapshotable is left out of snapshots entirely, name included, so it is lost on restart unless supplied again
	 * (command line, environment, system properties). Sensitive values such as private keys should not be snapshotable.
	 * A configuration value whose parameter was never declared is not snapshotable until a declaration says otherwise.</p>
	 * @param <P> this parameter type
	 * @param value whether or not to write the value to snapshots, true by default
	 * @return this
	 */
	public <P extends Parameter> P snapshotable(boolean value) { snapshotable = value; return (P)this; }
	
	/**
	 * Validates the provided value against the {@link #validator()} of this parameter.
	 * A missing value is checked as the declared default value, so a required parameter without one must be given; an
	 * explicit value, empty included, is checked as given. A JSON parameter with the {@link Rule#JSON_MAP} or
	 * {@link Rule#JSON_LIST} rule holds a map or a list: a value of any other type is refused, whatever its text.
	 * @param value the value to validate
	 * @return true if the value is valid for this parameter, false otherwise
	 */
	public boolean validate(Data value)
	{
		if( value == null || value.isNull() ) value = declaredDefault();
		if( value == null ) value = Data.empty();
		
		Predicate<Data> v = validator();
		if( v != null )
		{
			try { return v.test(value); }
			catch(Exception e)
			{
				Manager.of(Logger.class).fine(Parameter.class, e);
				return false;
			}
		}
		else return true;
	}
	
	/**
	 * The parameter validator
	 */
	private Predicate<Data> validator = (Data value) ->
	{
		String s = value.asString();
		if( s.length() == 0 && optional() ) return true;
		Data shape = emptyContainer();
		if( shape != null && (shape.isMap() ? !value.isMap() : !value.isList()) ) return false;
		if( s.length() < min() || s.length() > max() ) return false;
		if( values().size() > 0 && !values().contains(s) ) return false;
		if( rule() != null && !rule().test(s) ) return false;
		return true;
	};
	
	/**
	 * Returns the validator for this parameter.
	 * <p>The default validator is checking the <code>toString()</code> representation with
	 * regard to the {@link #optional()}, {@link #min()}, {@link #max()}, {@link #values()} and {@link #rule()}, and the
	 * type of the value of a JSON parameter that holds a map or a list ({@link Rule#JSON_MAP}, {@link Rule#JSON_LIST}).</p>
	 * <p>If you need a custom validation, then you should set one using {@link #validator(Predicate)}.</p> 
	 * @return the validator for this parameter
	 */
	public Predicate<Data> validator() { return validator; }
	
	/**
	 * Sets the validator for this parameter.
	 * <p>This method will replace the default validator so no other checks other than the one provided will be performed.</p>
	 * @param <P> this parameter type
	 * @param value the validator for this parameter
	 * @return this
	 */
	public <P extends Parameter> P validator(Predicate<Data> value) { this.validator = value; return (P)this; }
	
	/**
	 * The default value supplier
	 */
	private Supplier<Object> defaultValueSupplier = null;
	
	/**
	 * Returns the default value of this parameter. The default value of a JSON parameter given as text is the JSON
	 * text it holds, and it is decoded. A JSON parameter that holds a map or a list ({@link Rule#JSON_MAP},
	 * {@link Rule#JSON_LIST}) without a default value, or with a null one, reads as an empty map or list; it is still
	 * required unless optional.
	 * @return the default value of this parameter, a new empty map or list for such a JSON parameter without one, or
	 * null if no default value
	 */
	public Data defaultValue()
	{
		Data value = declaredDefault();
		return value == null ? emptyContainer() : value;
	}
	
	/**
	 * Returns the default value declared for this parameter, decoded
	 * @return the declared default value, or null if none is declared or it is null
	 */
	private Data declaredDefault()
	{
		try
		{
			if( defaultValueSupplier == null ) return null;
			Data value = decode(Data.of(defaultValueSupplier.get()));
			return value == null || value.isNull() ? null : value;
		}
		catch(Exception e)
		{
			Manager.of(Logger.class).finer(Parameter.class, e);
			return null;
		}
	}
	/**
	 * Returns a value as this parameter holds it: the text of a JSON parameter is decoded, any other value is kept as
	 * is. The text is trimmed first. An empty text is kept, to be checked as given, except on an optional parameter that
	 * holds a map or a list ({@link Rule#JSON_MAP}, {@link Rule#JSON_LIST}), where it is the empty one, as a JSON null
	 * is on any such parameter. A value is decoded once, where it enters the
	 * platform, and validated after.
	 * @param value the value given
	 * @return the value to validate and hold
	 * @throws IllegalArgumentException if the text of a JSON parameter nests deeper than {@link Json#MAX_DEPTH}
	 * levels or uses a container as an object key
	 */
	public Data decode(Data value)
	{
		if( value == null || !value.isString() || !Format.JSON.equals(format()) ) return value;
		String text = value.asString().strip();
		Data shape = emptyContainer();
		// an empty text is a value, checked as given: the empty container of an optional map or list, refused otherwise
		if( text.isEmpty() ) return shape != null && optional() ? shape : Data.of(text);
		Data decoded = Json.decode(text);
		// a JSON null on a map or a list is the empty one
		if( decoded.isNull() && shape != null ) return shape;
		return decoded;
	}
	
	/**
	 * Returns a new empty map or list for a JSON parameter that holds one
	 * @return an empty map for the {@link Rule#JSON_MAP} rule, an empty list for {@link Rule#JSON_LIST}, null otherwise
	 */
	private Data emptyContainer()
	{
		if( !Format.JSON.equals(format()) ) return null;
		if( rule() == Rule.JSON_MAP ) return Data.map();
		if( rule() == Rule.JSON_LIST ) return Data.list();
		return null;
	}
	
	/**
	 * Defines an optional default value for this parameter.
	 * CAUTION: use this method only for scalar values because the default value will be shared 
	 * for all instances of this parameter (i.e. for all entities).
	 * You should use the {@link #defaultValue(Supplier)} method to provide a unique object.
	 * @param <P> this parameter type
	 * @param value the default value
	 * @return this
	 */
	public <P extends Parameter> P defaultValue(Object value) { defaultValueSupplier = () -> value; return (P)this; }
	/**
	 * Defines an optional default value supplier for this parameter.
	 * <p>The supplier is called on every read of a parameter that holds no value, so each read gets its own default
	 * object rather than the shared one of {@link #defaultValue(Object)}. The default is never kept on the entity: to
	 * change a value, set the parameter.</p>
	 * @param <P> this parameter type
	 * @param supplier the default value supplier
	 * @return this
	 */
	public <P extends Parameter> P defaultValue(Supplier<Object> supplier) { defaultValueSupplier = supplier; return (P)this; }
	
	/**
	 * The binding pattern
	 */
	private static Pattern bindingPattern = Pattern.compile("\\$\\{([a-z]+):(.+?)\\}");
	
	/**
	 * The language prefix of a translation construct
	 */
	private static Pattern languagePattern = Pattern.compile("([a-z]{2}):(.+)", Pattern.DOTALL);
	
	/**
	 * Computes the final value of this parameter: the default value when no value is given, then the constructs of a
	 * bindable parameter substituted against the context.
	 * <p>The value is taken as given: a JSON parameter is decoded once, where its value enters the platform (the
	 * template, the direct set of an entity parameter, the configuration, the endpoint request), so a substituted value
	 * is always a text inside the structure, never a part of it.</p>
	 * @param value the parameter value
	 * @param context the current context
	 * @return the final parameter value, a copy when it is bound
	 * @throws IllegalStateException if a bound value nests deeper than {@link Json#MAX_DEPTH} levels or contains itself
	 * @see #bindable(boolean)
	 * @hidden
	 */
	@Internal
	public Data resolve(Data value, Data context)
	{
		if( value == null || value.isNull() )
		{
			Data v = defaultValue(); 
			if( v == null ) return Data.empty();
			else value = v;
		}
		if( value.isNull() || !bindable() ) return value;
		
		// the copy is bounded and holds no cycle: the binding walks it and substitutes in place
		return bind(value.clone(), context);
	}
	
	/**
	 * Substitutes the constructs of a text, or of each text held by a map or a list, in place
	 * @param value the value, a copy that may be changed
	 * @param context the context, may be null
	 * @return the value with its constructs substituted
	 */
	private static Data bind(Data value, Data context)
	{
		if( value.isMap() )
		{
			for( Map.Entry<String, Data> entry : value.entrySet() )
				entry.setValue(bind(entry.getValue(), context));
			return value;
		}
		if( value.isList() )
		{
			for( int i = 0; i < value.size(); i++ )
				value.set(i, bind(value.get(i), context));
			return value;
		}
		if( !value.isString() ) return value;
		
		// cheap check for bindable before the expensive regexp
		String literal = value.asString();
		if( literal.indexOf("${") < 0 ) return value;
		
		StringBuilder sb = new StringBuilder();
		Matcher matcher = bindingPattern.matcher(literal);
		while( matcher.find() )
		{
			String text = substitute(matcher.group(1), matcher.group(2), context);
			matcher.appendReplacement(sb, Matcher.quoteReplacement(text == null ? matcher.group() : text));
		}
		matcher.appendTail(sb);
		
		return Data.of(sb.toString());
	}
	
	/**
	 * Returns the text of one construct
	 * @param prefix the construct prefix
	 * @param name the construct content after the prefix
	 * @param context the context, may be null
	 * @return the text, or null to leave the construct as written
	 */
	private static String substitute(String prefix, String name, Data context)
	{
		try
		{
			switch(prefix)
			{
				case "context":
					if( context != null && context.is(Exportable.class) ) context = ((Exportable)context).export();
					return context != null ? context.getNested(name).asString() : "";
				case "config":
					Config config = Manager.of(Config.class);
					if( config == null ) return null;
					Parameter definition = config.definition(name);
					// a bindable configuration value is not substituted, so that no chain of bindings can form
					if( definition == null || !definition.snapshotable() || definition.bindable() ) return null;
					return Objects.requireNonNullElse(config.get(name).asString(), "");
				case "translate":
					Translator translator = Manager.of(Translator.class);
					if( translator == null ) return null;
					String language = translator.language();
					Matcher prefixed = languagePattern.matcher(name);
					if( prefixed.matches() )
					{
						language = prefixed.group(1);
						name = prefixed.group(2);
					}
					String[] parts = StringUtils.split(name, "|");
					if( parts.length == 0 ) return null;
					return StringUtils.substitute(translator.get(parts[0], language), "{}", Arrays.copyOfRange(parts, 1, parts.length));
				default:
					return null;
			}
		}
		catch(Exception e)
		{
			Manager.of(Logger.class).finer(Parameter.class, e);
			return null;
		}
	}
	
	/**
	 * Whether or not an empty value bypasses validation
	 */
	private boolean optional = false;
	/**
	 * Returns whether or not an empty value bypasses validation.
	 * @see #optional(boolean)
	 * @return true if an empty value is accepted without any further check
	 */
	public boolean optional() { return optional; }
	/**
	 * Sets whether or not an empty value bypasses validation.
	 *
	 * <p>When true, an empty value is accepted immediately and none of the other checks apply.
	 * When false, an empty value goes through the same checks as any other value, and is therefore
	 * still rejected by {@link #min(int)}, {@link #values(String...)} or {@link #rule(Predicate)}
	 * whenever they do not accept it.</p>
	 *
	 * <p>This is not a mandatory flag: an otherwise unconstrained parameter accepts an empty value
	 * whether it is optional or not. Requiring a value is expressed with <code>min(1)</code>.</p>
	 * @param value whether or not an empty value bypasses validation
	 * @return this
	 */
	public Parameter optional(boolean value) { this.optional = value; return this; }
	
	/**
	 * Minimum length of this parameter
	 */
	private int min = 0;
	/**
	 * Returns the minimum length of this parameter
	 * @return the minimum length of this parameter
	 */
	public int min() { return min; }
	/**
	 * Sets the minimum length of this parameter
	 * @param value the minimum length of this parameter
	 * @return this
	 */
	public Parameter min(int value) { this.min = value; return this; }
	
	/**
	 * Maximum length if this parameter
	 */
	private int max = Integer.MAX_VALUE;
	/**
	 * Returns the maximum length of this parameter
	 * @return the maximum length of this parameter
	 */
	public int max() { return max; }
	/**
	 * Sets the maximum length of this parameter
	 * @param value the maximum length of this parameter
	 * @return this
	 */
	public Parameter max(int value) { this.max = value; return this; }
	
	/**
	 * Set of acceptable values
	 */
	private Set<String> values = new HashSet<>();
	/**
	 * Returns the set of acceptable values
	 * @return the set of acceptable values
	 */
	public Set<String> values() { return values; }
	/**
	 * Sets the acceptable values. This method overrides the existing acceptables values with the ones provided.
	 * @param values the acceptable values
	 * @return this
	 */
	public Parameter values(String... values)
	{
		this.values.clear();
		if( values != null ) for( String v : values ) this.values.add(v);
		return this;
	}

	/**
	 * Specific validation rule
	 */
	private Predicate<String> rule = null;
	/**
	 * Returns the validation rule for this parameter
	 * @return the validation rule for this parameter
	 */
	public Predicate<String> rule() { return rule; }
	/**
	 * Sets the validation rule for this parameter
	 * @param value the validation rule for this parameter
	 * @return this
	 */
	public Parameter rule(Predicate<String> value) { this.rule = value; return this; }
	/**
	 * Sets the validation rule for this parameter as the specified character list.
	 * A null or empty character list means no rule.
	 * @param value the list of allowed characters
	 * @return this
	 */
	public Parameter rule(String value)
	{
		if( value == null || value.isEmpty() ) this.rule = null;
		else this.rule = (String input) -> { return StringUtils.isComposedOf(input, value); };
		return this;
	}

	@Override
	public Data export()
	{
		return Documented.super.export()
			.put("bindable", bindable())
			.put("snapshotable", snapshotable())
			.put("defaultValue", defaultValue())
			.put("optional", optional())
			.put("min", min())
			.put("max", max())
			.put("format", format())
			.put("values", values())
			.put("rule", rule != null);
	}
	
	/**
	 * This class provides default values that can be used in {@link Parameter#format(String)}.
	 */
	public static class Format
	{
		private Format() { /* no instances */ }
		public static final String TEXT = "text";
		public static final String LONGTEXT = "longtext";
		public static final String NUMBER = "number";
		public static final String PASSWORD = "password";
		public static final String BOOLEAN = "boolean";
		public static final String DATE = "date";
		public static final String TIME = "time";
		public static final String DATETIME = "datetime";
		public static final String JSON = "json";
		public static final String CODE = "code";
		public static final String SELECT = "select";
		public static final String OPAQUE = "opaque";
	}
	
	/**
	 * This class provides default values that can be used in {@link Parameter#rule(Predicate)}. 
	 */
	public static class Rule
	{
		private Rule() { /* no instances */ }
		
		/**
		 * Rule for upper case A-Z
		 */
		public static final Predicate<String> UPPER = StringUtils::isUpper;
		
		/**
		 * Rule for lower case a-z
		 */
		public static final Predicate<String> LOWER = StringUtils::isLower;
		
		/**
		 * Rule for digits 0-9
		 */
		public static final Predicate<String> DIGIT = StringUtils::isDigit;
		
		/**
		 * Rule for letters a-z A-Z
		 */
		public static final Predicate<String> ALPHA = StringUtils::isAlpha;
		
		/**
		 * Rule for letters and digits a-z A-Z 0-9
		 */
		public static final Predicate<String> ALPHANUM = StringUtils::isAlphaNum;
		
		/**
		 * Rule for letters, digits and space a-z A-Z 0-9
		 */
		public static final Predicate<String> ALPHANUMSPACE = (String value) -> StringUtils.isAlphaNum(value, true);
		
		/**
		 * Rule for boolean
		 */
		public static final Predicate<String> BOOLEAN = StringUtils::isBoolean;
		
		/**
		 * Rule for base64
		 */
		public static final Predicate<String> BASE64 = StringUtils::isBase64;
		
		/**
		 * Rule for hexa
		 */
		public static final Predicate<String> HEXA = StringUtils::isHexa;
		
		/**
		 * Rule for integer
		 */
		public static final Predicate<String> INTEGER = StringUtils::isInteger;
		
		/**
		 * Rule for floating point number
		 */
		public static final Predicate<String> FLOAT = StringUtils::isFloatingPoint;
		
		/**
		 * Rule for a value that is neither empty nor only white space
		 */
		public static final Predicate<String> NOT_BLANK = (String s) -> s != null && !s.isBlank();
		
		/**
		 * Rule for routing path
		 */
		public static final Predicate<String> PATH = StringUtils::isPath;
		
		/**
		 * Rule for routing path with wildcards
		 */
		public static final Predicate<String> WILDCARD_PATH = StringUtils::isWildcardPath;
		
		/**
		 * Rule for entity id
		 */
		public static final Predicate<String> ID = StringUtils::isId;
		
		/**
		 * Rule for email address
		 */
		public static final Predicate<String> EMAIL = StringUtils::isEmailSimple;
		
		/**
		 * Rule for file name: letters, digits, space, <code>-</code>, <code>_</code> and <code>.</code>.
		 * A file name is not empty and is not one of the two directory references <code>.</code> and <code>..</code>
		 */
		public static final Predicate<String> FILENAME = (String value) -> value != null && !value.isEmpty() && !value.equals(".") && !value.equals("..")
			&& StringUtils.isComposedOf(value, "abcdefghijklmnopqrstuvwxyz ABCDEFGHIJKLMNOPQRSTUVWXYZ-0123456789_.");
		
		/**
		 * Rule for URL
		 */
		public static final Predicate<String> URL = StringUtils::isUrlSimple;
		
		/**
		 * Rule for JSON Object.
		 * On a text, a simple check that it is enclosed in braces. On a JSON parameter, this rule itself (not a
		 * predicate composed with it) also means the parameter holds a map, and reads as an empty map without a value.
		 */
		public static final Predicate<String> JSON_MAP = (String value) -> value != null && value.startsWith("{") && value.endsWith("}");
		
		/**
		 * Rule for JSON Array.
		 * On a text, a simple check that it is enclosed in brackets. On a JSON parameter, this rule itself (not a
		 * predicate composed with it) also means the parameter holds a list, and reads as an empty list without a value.
		 */
		public static final Predicate<String> JSON_LIST = (String value) -> value != null && value.startsWith("[") && value.endsWith("]");
	}
}
