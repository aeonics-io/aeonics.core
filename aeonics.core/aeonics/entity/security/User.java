package aeonics.entity.security;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

import aeonics.data.Data;
import aeonics.entity.Entity;
import aeonics.entity.Registry;
import aeonics.manager.Security;
import aeonics.template.Item;
import aeonics.template.Parameter;
import aeonics.template.Relationship;
import aeonics.template.Template;
import aeonics.util.StringUtils;
import aeonics.util.Snapshotable.SnapshotMode;
import aeonics.util.Tuples.Tuple;

/**
 * This item plays a role in the definition of the {@link Security}.
 * It represents a login to the system, whether or not it is linked to a physical person, a service, or a device is
 * left at the sole discretion of the security {@link Provider}.
 * 
 * <p><b>Important implementation notes:</b></p>
 * <p>The {@link Type#id()} is the unique identifier for a user, it does not carry information but is used to reference users.
 * You should avoid duplicate IDs and those must be stable over time: never change and the same user must always have the same ID.</p>
 * 
 * <p>The {@link Type#name()} is the login of the user, used to perform the authentication. It can be of any form: email,
 * login name or opaque credentials. Two users never share a name, in any letter case: a creation or an update that
 * would give a user the name of another user is refused. A user is found in the registry by its id or its name, never
 * by its display name.</p>
 * 
 * <p>The {@link Type#displayName()} is the friendly name of the user, free text shown to people. Display names may
 * repeat, so <b>never</b> rely on this information to identify a user.</p>
 * 
 * <p>Any other property or profile information is not included by default, you can add them in the custom attributes property, fetch them somehow, or add
 * a related profile entity.</p>
 * <p>Example:</p>
 * <pre>
 * id: 12345-678910
 * name: john.doe@example.com
 * display_name: Monster2023
 * email: john.doe@example.com (custom attribute)
 * firstname: John (custom attribute)
 * lastname: Doe (custom attribute)
 * </pre>
 */
public class User extends Item<User.Type>
{
	public static final User.Type ANONYMOUS = new User().template().create(Data.map().put("id", "10000000-1100000000000000"))
		.name("ANONYMOUS").internal(true).snapshotMode(SnapshotMode.UPDATE);
	public static final User.Type SYSTEM = new User().template().create(Data.map().put("id", "10000000-1200000000000000"))
		.name("SYSTEM").internal(true).snapshotMode(SnapshotMode.UPDATE);
	
	/**
	 * Superclass for all user entities.
	 */
	public static class Type extends Entity
	{
		/**
		 * The lock that guards the authentication state of this user, gone with the user
		 */
		private final Object lock = new Object();
		
		/**
		 * Returns the lock that guards the authentication state of this user: its sign-in attempts, its second factor
		 * checks, enrolments and removals run one at a time under it. It is held only for the length of one such step,
		 * and never while authenticating or confirming another user.
		 * @return the lock of this user
		 */
		public Object lock() { return lock; }
		
		/**
		 * Returns the friendly name of the user, or its name (the login) when it has none.
		 * Display names may repeat: never use it to identify a user.
		 * @return the display name
		 */
		public String displayName()
		{
			String value = valueOf("display_name").asString();
			return value == null || value.isBlank() ? name() : value;
		}
		
		/**
		 * Returns true if this user is active
		 * @return true if this user is active
		 */
		public boolean active() { return valueOf("active").asBool(); }
		
		/**
		 * Hardcoded category to the {@link User} class
		 */
		@Override
		public final String category() { return StringUtils.toLowerCase(User.class); }
		
		/**
		 * Checks if a user is a member of the specified group
		 * @param group the group
		 * @return true if the user is a member of the group
		 */
		public boolean isMemberOf(String group)
		{
			Group.Type g = Registry.of(Group.class).get(group);
			if( g == null ) return false;
			return isMemberOf(g);
		}
		
		/**
		 * Checks if a user is a member of the specified group
		 * @param group the group
		 * @return true if the user is a member of the group
		 */
		public boolean isMemberOf(Group.Type group)
		{
			if( group == null ) return false;
			
			for( Tuple<Entity, Data> g : relations("groups") )
			{
				if( group.equals(g.a) )
					return true;
			}
			
			return false;
		}
		
		/**
		 * Checks if a user has the specified role.
		 * The verification is performed directly or via the user group memberships.
		 * @param role the role
		 * @return true if the user has the role
		 */
		public boolean hasRole(String role)
		{
			Role.Type r = Registry.of(Role.class).get(role);
			if( r == null ) return false;
			return hasRole(r);
		}
		
		/**
		 * Checks if a user has the specified role.
		 * The verification is performed directly or via the user group memberships.
		 * A link to a deleted role or group is ignored.
		 * @param role the role
		 * @return true if the user has the role
		 */
		public boolean hasRole(Role.Type role)
		{
			if( role == null ) return false;
			
			for( Tuple<Entity, Data> r : relations("roles") )
			{
				if( role.equals(r.a) )
					return true;
			}
			
			// a deleted group is a leftover link: skip it
			for( Tuple<Entity, Data> g : relations("groups") )
			{
				if( g.a == null ) continue;
				for( Tuple<Entity, Data> r : g.a.relations("roles") )
				{
					if( role.equals(r.a) )
						return true;
				}
			}
			
			return false;
		}
		
		/**
		 * Returns a list of role names for this user.
		 * If a role in inherited by a group membership, it is included in the list.
		 * A link to a deleted role or group is ignored.
		 * The returned list is a shallow copy, modifications will not be reflected.
		 * @return the list of role names for this user.
		 */
		public Set<String> roles()
		{
			HashSet<String> names = new HashSet<>();
			
			// a deleted role or group is a leftover link: skip it
			for( Tuple<Entity, Data> r : relations("roles") )
				if( r.a != null ) names.add(r.a.name());
			
			for( Tuple<Entity, Data> g : relations("groups") )
			{
				if( g.a == null ) continue;
				for( Tuple<Entity, Data> r : g.a.relations("roles") )
					if( r.a != null ) names.add(r.a.name());
			}
			
			return names;
		}
		
		/**
		 * Returns a list of group names for this user.
		 * A link to a deleted group is ignored.
		 * The returned list is a shallow copy, modifications will not be reflected.
		 * @return the list of group names for this user.
		 */
		public Set<String> groups()
		{
			HashSet<String> names = new HashSet<>();
			
			// a deleted group is a leftover link: skip it
			for( Tuple<Entity, Data> g : relations("groups") )
				if( g.a != null ) names.add(g.a.name());
			
			return names;
		}
		
		/**
		 * Returns the user attributes.
		 * <p>To change them, set the parameter with the changed map: a user without attributes returns a new empty map
		 * on each call, which is not kept on the user.</p>
		 * @return the user attributes
		 */
		public Data attributes()
		{
			return valueOf("attributes");
		}
	}
	
	/**
	 * Refuses a text holding a character that could mislead a reader or break where the text is written: the quotes
	 * and angle brackets of markup and identities (<code>&lt; &gt; "</code>), the escape and code characters
	 * (the backslash and the back quote), control characters, invisible formatting characters (zero width and
	 * direction marks), line and paragraph separators, spaces other than the plain space, private use, unassigned and
	 * lone surrogate characters. The single quote, <code>@</code> and the other punctuation are allowed.
	 * @param text the text
	 * @param what what the text is, for the message
	 * @throws IllegalArgumentException if the text holds such a character
	 */
	private static void refuseMisleading(String text, String what)
	{
		text.codePoints().forEach(c ->
		{
			int type = Character.getType(c);
			if( c == '<' || c == '>' || c == '"' || c == '\\' || c == '`'
				|| type == Character.CONTROL || type == Character.FORMAT
				|| type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
				|| (type == Character.SPACE_SEPARATOR && c != ' ')
				|| type == Character.PRIVATE_USE || type == Character.UNASSIGNED || type == Character.SURROGATE )
				throw new IllegalArgumentException("The " + what + " of a user must not hold the character U+" + String.format("%04X", c));
		});
	}
	
	protected Class<? extends User.Type> defaultTarget() { return User.Type.class; }
	protected Supplier<? extends User.Type> defaultCreator() { return User.Type::new; }
	protected Class<? extends User> category() { return User.class; }

	@Override
	public Template<? extends User.Type> template()
	{
		return super.template()
			.summary("User")
			.description("Users represents a login to the system and can be linked to groups and roles. Users can only login if they are supported by a security provider. "
				+ "The name of a user is its login: two users never share a name, in any letter case. It is trimmed, and follows the same character rules as the display name.")
			.add(new Parameter("active")
				.summary("Active")
				.description("Whether or not this user is active")
				.rule(Parameter.Rule.BOOLEAN)
				.format(Parameter.Format.BOOLEAN)
				.optional(true)
				.defaultValue(true))
			.add(new Parameter("display_name")
				.summary("Display name")
				.description("The friendly name of the user, shown to people. It may repeat, so it never identifies a user. When it is not set, the name of the user is shown. "
					+ "It is trimmed, and refused when it holds < > \" \\ ` or an invisible, control or unusual space character.")
				.format(Parameter.Format.TEXT)
				.optional(true))
			.add(new Parameter("attributes")
				.summary("Attributes")
				.description("Additional user attributes in the form of a data map.")
				.rule(Parameter.Rule.JSON_MAP)
				.format(Parameter.Format.JSON)
				.optional(true))
			.add(new Relationship("roles")
				.category(Role.class)
				.summary("Roles")
				.description("List of user roles."))
			.add(new Relationship("groups")
				.category(Group.class)
				.summary("Groups")
				.description("List of user groups."))
			.onValidate((data, existing) ->
			{
				// copied and pasted text often carries blanks around it: the name and the display name are trimmed
				if( data.isMap("parameters") && data.get("parameters").containsKey("display_name") && !data.get("parameters").isNull("display_name") )
				{
					String display = data.get("parameters").asString("display_name").strip();
					refuseMisleading(display, "display name");
					data.get("parameters").put("display_name", display);
				}
				
				if( !data.containsKey("name") ) return;
				String name = data.asString("name").strip();
				if( name.isEmpty() ) throw new IllegalArgumentException("The name of a user is its login, it must not be blank");
				// a name of the id form could never be found as a login, and could pass for the id of another user
				if( StringUtils.isId(name) ) throw new IllegalArgumentException("The name of a user must not have the form of an id");
				refuseMisleading(name, "name");
				String id = existing != null ? existing.id() : data.asString("id");
				for( User.Type user : Registry.of(User.class) )
					if( !user.id().equals(id) && name.equalsIgnoreCase(user.name()) )
						throw new IllegalArgumentException("Another user already has the name " + name);
				data.put("name", name);
			})
			;
	}
}
