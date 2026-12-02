package aeonics.util;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import aeonics.data.Data;
import aeonics.util.Functions.BiFunction;
import aeonics.util.Functions.Function;

/**
 * Simple fast alternatives to regular String operations
 */
public class StringUtils
{
	private StringUtils() { /* no instances */ }
	
	/**
	 * Splits the input string at the specified delimiter.
	 * This method is similar to <code>String.split()</code> but does not use regex.
	 * Inner and leading empty parts are kept, any empty trailing parts are removed from the returning array
	 * (so an empty input gives no part at all).
	 * A null or empty delimiter never matches: the input is the only part.
	 * @param input the input string
	 * @param delimiter the delimiter
	 * @return the sliced string parts
	 */
	public static String[] split(String input, String delimiter)
	{
		ArrayList<String> parts = new ArrayList<>();
		
		int i = 0, mark = 0;
		while( delimiter != null && !delimiter.isEmpty() && (i = input.indexOf(delimiter, mark)) != -1 )
		{
			parts.add(input.substring(mark, i));
			mark = i+delimiter.length();
		}
		parts.add(input.substring(mark));
		
		// remove trailing empty values to mimick String.split()
		for( i = parts.size()-1; i >= 0 && parts.get(i).isEmpty(); i-- )
			parts.remove(i);
		
		return parts.toArray(new String[0]);
	}
	
	/**
	 * Performs a substitution of all tokens in the original text with the provided values in order.
	 * If some tokens do not have a matching value, they are replaced by an empty string.
	 * @param text the original text
	 * @param token the token to replace
	 * @param values the values to substitute
	 * @return the substituted text
	 */
	public static String substitute(String text, String token, String... values)
	{
		if( text == null || text.isEmpty() ) return "";
		if( token == null || token.isEmpty() ) return text;
		
		StringBuilder b = new StringBuilder(text.length());
		
		int i = 0, mark = 0, v = 0;
		while( (i = text.indexOf(token, mark)) != -1 )
		{
			b.append(text, mark, i);
			if( values.length > v )
			{
				b.append(values[v]);
				v++;
			}
			mark = i+token.length();
		}
		b.append(text, mark, text.length());
		
		return b.toString();
	}
	
	/**
	 * Performs a substitution of all <code>{{name}}</code> tokens in the original text with the provided values.
	 * If some tokens do not have a matching value, they are replaced by an empty string.
	 * @param text the original text
	 * @param values the values to substitute
	 * @return the substituted text
	 */
	public static String substitute(String text, Data values)
	{
		return substitute(text, values, (s) -> s);
	}
	
	/**
	 * Performs a substitution of all <code>{{name}}</code> tokens in the original text with the provided values.
	 * If some tokens do not have a matching value, they are replaced by an empty string.
	 * @param text the original text
	 * @param values the values to substitute
	 * @param normalizer the text escaping or normalizing function
	 * @return the substituted text
	 */
	public static String substitute(String text, Data values, Function<String, String> normalizer)
	{
		return substitute(text, values, (BiFunction<String, String, String>) (value, name) -> normalizer.apply(value));
	}

	/**
	 * Performs a substitution of all <code>{{name}}</code> tokens in the original text with the provided values.
	 * If some tokens do not have a matching value, they are replaced by an empty string.
	 * Text that is not a complete token, such as an unclosed <code>{{</code>, is kept as is.
	 * The normalizer receives both the value and the token name, allowing different processing based on the token.
	 * @param text the original text
	 * @param values the values to substitute
	 * @param normalizer the text escaping or normalizing function that receives (value, name)
	 * @return the substituted text
	 */
	public static String substitute(String text, Data values, BiFunction<String, String, String> normalizer)
	{
		if( text == null || text.isEmpty() ) return "";
		if( values == null || !values.isMap() ) values = Data.map();

		StringBuilder b = new StringBuilder(text.length());

		int i = 0, mark = 0;
		while( (i = text.indexOf("{{", mark)) != -1 )
		{
			b.append(text, mark, i);

			mark = i;
			i = text.indexOf("}}", i+2);
			// an unclosed token is kept as is
			if( i < 0 ) break;

			String name = text.substring(mark+2, i);
			if( values.containsKey(name) )
			{
				try { b.append(normalizer.apply(values.asString(name), name)); }
				catch(Exception e) { /* treat as blank */ }
			}

			mark = i+2;
		}
		b.append(text, mark, text.length());

		return b.toString();
	}
	
	/**
	 * The Class<?> cache for toLowerCase: thread safe, and the entry goes with the class
	 */
	private static final ClassValue<String> c1 = new ClassValue<String>()
	{
		protected String computeValue(Class<?> c) { return c.getName().toLowerCase(Locale.ROOT); }
	};
	
	/**
	 * Converts the provided class's fully qualified name, as per {@link Class#getName()}, to lowercase.
	 * For example, the class {@code aeonics.entity.security.User} gives {@code aeonics.entity.security.user}.
	 * @param clazz the class instance
	 * @return the lower case fully qualified class name, or an empty string if the class is null
	 */
	public static String toLowerCase(Class<?> clazz)
	{
		if( clazz == null ) return "";
		return c1.get(clazz);
	}
	
	/**
	 * Converts the provided string to lowercase
	 * @param string the input string
	 * @return the lower case of the input string
	 */
	public static String toLowerCase(String string)
	{
		if( string == null || string.isEmpty() ) return "";
		return string.toLowerCase(Locale.ROOT);
	}
	
	/**
	 * Checks if the subject matches the pattern.
	 * <p>The subject and pattern are sequence of possibly multiple words separated by a boundary character. The following rules apply:</p>
	 * <ul><li>The subject word boundary character is '/': a '.' is an ordinary character.
	 * Use the explicit form to delimit words on other characters.</li>
	 * <li>The pattern word wildcard character is either '+' or '*'.</li>
	 * <li>The pattern global wildcard character is '#'.</li>
	 * <li>The pattern can be inverted with a single leading '!' character.</li>
	 * <li>Both the subject and pattern are trimmed from leading and trailing word boundary or space characters.</li>
	 * <li>In the pattern, if some characters follow a word wildcard, they are ignored until the next word. 
	 * If some characters follow a global wildcard, they are ignored overall.
	 * If multiple wildcard characters follow each other, they are ignored.</li>
	 * <li>If any of the subject or pattern is null, then it is never a match</li>
	 * <li>An empty word is valid except at the beginning or the end in which case they are trimmed.</li>
	 * <li>A subject left with no word at all is matched only by a pattern that requires none,
	 * that is an equally empty pattern or a global wildcard. A word wildcard always demands a word.</li>
	 * </ul>
	 * @param subject the subject to match
	 * @param pattern the matching rule
	 * @return true if the subject matches the pattern
	 */
	public static boolean simplePathMatches(String pattern, String subject) { return simplePathMatches(pattern, subject, defaultWordWildcards, defaultGlobalWildcards, defaultNegators, defaultWordDelimiters); }
	
	/**
	 * Default word wildcards used by {@link #simplePathMatches(String, String)}: <code>+</code> and <code>*</code>.
	 */
	public static final char[] defaultWordWildcards = new char[] { '+', '*' };
	/**
	 * Default global wildcards used by {@link #simplePathMatches(String, String)}: <code>#</code>.
	 */
	public static final char[] defaultGlobalWildcards = new char[] { '#' };
	/**
	 * Default negators used by {@link #simplePathMatches(String, String)}: <code>!</code>.
	 */
	public static final char[] defaultNegators = new char[] { '!' };
	/**
	 * Default word delimiters used by {@link #simplePathMatches(String, String)}: <code>/</code>.
	 */
	public static final char[] defaultWordDelimiters = new char[] { '/' };
	
	/**
	 * Checks if the needle is in the haystack
	 * @param haystack the haystack
	 * @param needle the needle
	 * @return true if the needle is in the haystack
	 */
	private static boolean inArray(char[] haystack, char needle) { for( char hay : haystack ) if( hay == needle ) return true; return false; }
	
	/**
	 * Checks if the subject matches the pattern.
	 * <p>The subject and pattern are sequence of possibly multiple words separated by a boundary character. The following rules apply:</p>
	 * <ul>
	 * <li>Both the subject and pattern are trimmed from leading and trailing word boundary or space characters.</li>
	 * <li>In the pattern, if some characters follow a word wildcard, they are ignored until the next word. 
	 * If some characters follow a global wildcard, they are ignored overall.
	 * If multiple wildcard characters follow each other, they are ignored.</li>
	 * <li>If any of the subject or pattern is null, then it is never a match</li>
	 * <li>An empty word is valid except at the beginning or the end in which case they are trimmed.</li>
	 * <li>A subject left with no word at all is matched only by a pattern that requires none,
	 * that is an equally empty pattern or a global wildcard. A word wildcard always demands a word.</li>
	 * </ul>
	 * @param subject the subject to match
	 * @param pattern the matching rule
	 * @param wordWildcards the list of characters that act as word wildcards
	 * @param globalWildcards the list of characters that act as global wildcards
	 * @param negators the list of characters that act as negators
	 * @param wordDelimiters the list of characters that act as word delimiters
	 * @return true if the subject matches the pattern
	 */
	public static boolean simplePathMatches(String pattern, String subject, char[] wordWildcards, char[] globalWildcards, char[] negators, char[] wordDelimiters)
	{
		int pattern_index = 0, subject_index = 0;
		
		// ====================
		// 1. check if we should invert the pattern
		boolean invert = false;
		if( pattern != null && pattern.length() > 0 && inArray(negators, pattern.charAt(0)) ) { pattern_index = 1; invert = true; }

		// ====================
		// 2. in case any of them are null
		// the empty checks happen after trimming, in step 5
		if( pattern == null || subject == null ) return false;
		int pattern_size = pattern.length(), subject_size = subject.length();
		
		char p, s;
		
		// ====================
		// 3. skip leading word separators or spaces
		for( ; pattern_index < pattern_size; pattern_index++ )
		{
			p = pattern.charAt(pattern_index);
			if( !inArray(wordDelimiters, p) && p != ' ' )
				break;
		}
		for( ; subject_index < subject_size; subject_index++ )
		{
			s = subject.charAt(subject_index);
			if( !inArray(wordDelimiters, s) && s != ' ' )
				break;
		}
		
		// ====================
		// 4. skip trailing word separators or spaces
		for( ; pattern_index < pattern_size; pattern_size-- )
		{
			p = pattern.charAt(pattern_size-1);
			if( !inArray(wordDelimiters, p) && p != ' ' )
				break;
		}
		for( ; subject_index < subject_size; subject_size-- )
		{
			s = subject.charAt(subject_size-1);
			if( !inArray(wordDelimiters, s) && s != ' ' )
				break;
		}
		
		// ====================
		// 5. quick checks
		// the trimming above moves the boundaries instead of the string, so emptiness
		// is the span being empty, never the size being zero
		if( pattern_size == pattern_index ) return (invert ? subject_index < subject_size : subject_index == subject_size);
		if( subject_size == subject_index )
		{
			// there is no word at all left to match, and only a global wildcard matches nothing
			if( inArray(globalWildcards, pattern.charAt(pattern_index)) ) return (invert ? false : true);
			return (invert ? true : false);
		}
		// compared on the spans, so that the leading negator is not part of the subject
		if( pattern_size - pattern_index == subject_size - subject_index
			&& pattern.regionMatches(pattern_index, subject, subject_index, pattern_size - pattern_index) )
			return (invert ? false : true);
		
		for( ; pattern_index < pattern_size && subject_index < subject_size; subject_index++ )
		{
			p = pattern.charAt(pattern_index);
			s = subject.charAt(subject_index);
			
			// ====================
			// 6. pattern has global wildcard -> match
			if( inArray(globalWildcards, p) ) return (invert ? false : true);
			
			// ====================
			// 7. pattern has word wildcard -> skip subject word and remaining pattern if needed
			if( inArray(wordWildcards, p) )
			{
				for( ; pattern_index < pattern_size; pattern_index++ )
				{
					p = pattern.charAt(pattern_index);
					if( inArray(wordDelimiters, p) )
						break;
					if( inArray(globalWildcards, p) ) return (invert ? false : true);
				}
				for( ; subject_index < subject_size; subject_index++ )
				{
					s = subject.charAt(subject_index);
					if( inArray(wordDelimiters, s) )
						break;
				}
				subject_index--; // because will be ++ in the for loop
				continue;
			}
			
			// ====================
			// 8. check if both are at a word separator
			if( inArray(wordDelimiters, p) )
			{
				if( !inArray(wordDelimiters, s) ) return (invert ? true : false);
				pattern_index++;
				continue;
			}
			
			// ====================
			// 9. check if current letter match
			if( s != p ) return (invert ? true : false);
			
			pattern_index++;
		}
		
		// ====================
		// 10. we did not match the entire subject
		if( subject_index < subject_size )
			return (invert ? true : false);
		
		// ====================
		// 11. we did not check the entire pattern
		if( pattern_index < pattern_size )
		{
			for( ; pattern_index < pattern_size; pattern_index++ )
			{
				p = pattern.charAt(pattern_index);
				if( inArray(globalWildcards, p) ) return (invert ? false : true);
				if( inArray(wordWildcards, p) )
				{
					for( ; pattern_index < pattern_size; pattern_index++ )
					{
						p = pattern.charAt(pattern_index);
						if( inArray(wordDelimiters, p) )
							break;
						if( inArray(globalWildcards, p) ) return (invert ? false : true);
					}
					continue;
				}
				return (invert ? true : false);
			}
		}
		
		// ====================
		// 12. it is a match
		return (invert ? false : true);
	}
	
	/**
	 * Removes the specified characters from the front and end of the input string.
	 * @param input the input string
	 * @param trim all characters that shall be removed
	 * @return the trimmed string
	 */
	public static String trim(String input, char...trim)
	{
		if( input == null || input.isEmpty() ) return input;
		
		int start = 0, end = input.length();
		
		for( int i = 0; i < input.length(); i++ )
		{
			char s = input.charAt(i);
			char e = input.charAt(input.length()-i-1);
			for( int j = 0; j < trim.length; j++ )
			{
				char c = trim[j];
				if( s == c && start == i ) start++;
				if( e == c && end == input.length()-i) end--;
			}
			
			if( start >= end ) return "";
			if( start < i && end > input.length()-i ) break;
		}
		
		return input.substring(start, end);
	}
	
	/**
	 * Remove characters from the end of the input string.
	 * Removing more characters than there are leaves an empty string.
	 * @param s the input string
	 * @param i the number of chars remove (positive or negative yields the same result)
	 * @return the truncated string, or null if the input is null
	 */
	public static String truncate(String s, int i)
	{
		if( s == null ) return null;
		long keep = (long) s.length() - Math.abs((long) i);
		return s.substring(0, keep < 0 ? 0 : (int) keep);
	}
	
	/**
	 * Checks if the input string contains any of the provided characters
	 * @param s the input string
	 * @param characters list of characters
	 * @return true if the string contains any of the specified characters
	 */
	public static boolean contains(String s, CharSequence characters)
	{
		if( characters == null || characters.length() == 0 ) return false;
		
		for( int i = 0; i < characters.length(); i++ )
		{
			if( s.indexOf(characters.charAt(i)) >= 0 )
				return true;
		}
		return false;
	}
	
	/**
	 * Checks if the input string is composed only of the provided characters
	 * @param s the input string
	 * @param characters list of characters
	 * @return true if the string is composed only of the specified characters, false if the string is null
	 */
	public static boolean isComposedOf(String s, String characters)
	{
		if( s == null || characters == null || characters.length() == 0 ) return false;
		
		int ca = 0;
		int cb = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			ca = s.codePointAt(i);
			boolean found = false;
			for( int j = 0; j < characters.length(); j++ )
			{
				cb = characters.codePointAt(j);
				if( ca == cb )
				{
					found = true;
					break;
				}
			}
			if( !found ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of digits (0-9)
	 * @param s the input string
	 * @return true if the string only contains digits
	 */
	public static boolean isDigit(String s) { return isDigit(s, false); }
	
	/**
	 * Checks if the input string is composed only of digits (0-9)
	 * @param s the input string
	 * @param allowSpace if true, spaces are allowed too
	 * @return true if the string only contains digits
	 */
	public static boolean isDigit(String s, boolean allowSpace)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > '9' )
			{
				if( !(allowSpace && cp == ' ') )
					return false;
			}
		}
		return true;
	}
	
	/**
	 * Checks if the input string holds UTF-8 text as raw octets, one char per octet (a string read from bytes as
	 * ISO-8859-1). The octets must be well-formed UTF-8 (RFC 3629): no overlong form, no encoded surrogate and nothing
	 * above U+10FFFF. Text control characters are limited to tab, line feed and carriage return: any other control
	 * character (C0 or DEL) makes the string not text. A char above U+00FF is not an octet: the string is characters,
	 * not UTF-8 octets.
	 * @param s the input string
	 * @return true if the string holds UTF-8 text octets, also when it is ASCII only; false if it is null
	 */
	public static boolean isUtf8(String s)
	{
		if( s == null ) return false;
		
		for( int i = 0, l = s.length(); i < l; i++ )
		{
			int c = s.charAt(i);
			if( c > 0xFF ) return false;
			if( c < 0x80 )
			{
				if( isControl(c) ) return false;
				continue;
			}
			
			// the lead octet gives the length of the sequence and the range of its second octet
			int more, low = 0x80, high = 0xBF;
			if( c >= 0xC2 && c <= 0xDF ) more = 1;
			else if( c == 0xE0 ) { more = 2; low = 0xA0; }
			else if( c == 0xED ) { more = 2; high = 0x9F; }
			else if( c >= 0xE1 && c <= 0xEF ) more = 2;
			else if( c == 0xF0 ) { more = 3; low = 0x90; }
			else if( c == 0xF4 ) { more = 3; high = 0x8F; }
			else if( c >= 0xF1 && c <= 0xF3 ) more = 3;
			else return false;
			
			if( i + more >= l ) return false;
			for( int j = 1; j <= more; j++ )
			{
				int next = s.charAt(i + j);
				if( j == 1 ? (next < low || next > high) : (next < 0x80 || next > 0xBF) ) return false;
			}
			i += more;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is ASCII text: chars from U+0020 to U+007E, plus tab, line feed and carriage
	 * return. Any other control character (C0 or DEL) or any char above U+007E makes it not ASCII text.
	 * @param s the input string
	 * @return true if the string is ASCII text; false if it is null
	 */
	public static boolean isAscii(String s)
	{
		if( s == null ) return false;
		for( int i = 0, l = s.length(); i < l; i++ )
		{
			int c = s.charAt(i);
			if( c > 0x7E || isControl(c) ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if an ASCII char is a control character that text does not hold: C0 except tab, line feed and carriage
	 * return, and DEL
	 * @param c the char
	 * @return true if it is such a control character
	 */
	private static boolean isControl(int c)
	{
		return (c < 0x20 && c != '\t' && c != '\n' && c != '\r') || c == 0x7F;
	}
	
	/**
	 * Checks if the input string is composed only of digits (0-9) eventually preceded by the minus sign.
	 * At least one digit is required: a sign alone is not an integer.
	 * @param s the input string
	 * @return true if the string only contains digits eventually preceded by the minus sign
	 */
	public static boolean isInteger(String s)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		int i = 0;
		if( s.codePointAt(0) == '-' ) i++;
		if( i >= s.length() ) return false;
		for( ; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > '9' )
				return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of digits (0-9) eventually preceded by the minus sign and may contain one decimal point separator.
	 * The number may be followed by an exponent, introduced by the <code>e</code> or <code>E</code> marker.
	 * At least one digit is required before the exponent and after the exponent marker: a sign, a point
	 * or an exponent marker alone is not a number.
	 * @param s the input string
	 * @return true if the string only contains digits eventually preceded by the minus sign and may contain one decimal point separator
	 */
	public static boolean isFloatingPoint(String s)
	{
		if( s == null || s.length() == 0 ) return false;
		
		boolean point = false;
		boolean e = false;
		boolean digit = false;
		int cp = 0;
		int i = 0;
		if( s.codePointAt(0) == '-' ) i++;
		for( ; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp == '.' )
			{
				if( point || e ) return false;
				point = true;
			}
			else if( cp == 'e' || cp == 'E' )
			{
				if( e || !digit ) return false;
				e = true;
				digit = false;
			}
			else if( cp < '0' || cp > '9' )
				return false;
			else
				digit = true;
		}
		return digit;
	}
	
	/**
	 * Checks if the input string is composed only of lower case characters (a-z)
	 * @param s the input string
	 * @return true if the string only contains lower case characters
	 */
	public static boolean isLower(String s) { return isLower(s, false); }
	
	/**
	 * Checks if the input string is composed only of lower case characters (a-z)
	 * @param s the input string
	 * @param allowSpace if true, spaces are allowed too
	 * @return true if the string only contains lower case characters
	 */
	public static boolean isLower(String s, boolean allowSpace)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < 'a' || cp > 'z' )
			{
				if( !(allowSpace && cp == ' ') )
					return false;
			}
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of upper case characters (A-Z)
	 * @param s the input string
	 * @return true if the string only contains upper case characters
	 */
	public static boolean isUpper(String s) { return isUpper(s, false); }
	
	/**
	 * Checks if the input string is composed only of upper case characters (A-Z)
	 * @param s the input string
	 * @param allowSpace if true, spaces are allowed too
	 * @return true if the string only contains upper case characters
	 */
	public static boolean isUpper(String s, boolean allowSpace)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < 'A' || cp > 'Z' )
			{
				if( !(allowSpace && cp == ' ') )
					return false;
			}
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of alphabetic characters (a-z A-Z)
	 * @param s the input string
	 * @return true if the string only contains alphanumeric characters
	 */
	public static boolean isAlpha(String s) { return isAlpha(s, false); }
	
	/**
	 * Checks if the input string is composed only of alphabetic characters (a-z A-Z)
	 * @param s the input string
	 * @param allowSpace if true, spaces are allowed too
	 * @return true if the string only contains alphanumeric characters
	 */
	public static boolean isAlpha(String s, boolean allowSpace)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < 'A' || cp > 'z' )
			{
				if( !(allowSpace && cp == ' ') )
					return false;
			}
			if( cp > 'Z' && cp < 'a' ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of alphanumeric characters (a-z A-Z 0-9)
	 * @param s the input string
	 * @return true if the string only contains alphanumeric characters
	 */
	public static boolean isAlphaNum(String s) { return isAlphaNum(s, false); }
	
	/**
	 * Checks if the input string is composed only of alphanumeric characters (a-z A-Z 0-9)
	 * @param s the input string
	 * @param allowSpace if true, spaces are allowed too
	 * @return true if the string only contains alphanumeric characters
	 */
	public static boolean isAlphaNum(String s, boolean allowSpace)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > 'z' )
			{
				if( !(allowSpace && cp == ' ') )
					return false;
			}
			if( cp > '9' && cp < 'A' ) return false;
			if( cp > 'Z' && cp < 'a' ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of lower case hexadecimal characters (a-f 0-9)
	 * @param s the input string
	 * @return true if the string only contains lower case hexadecimal characters
	 */
	public static boolean isHexaLower(String s) { return isHexaLower(s, 0); }
	
	/**
	 * Checks if the input string is composed only of lower case hexadecimal characters (a-f 0-9)
	 * @param s the input string
	 * @param maxLength the maximum length (&lt;= 0 for unspecified)
	 * @return true if the string only contains lower case hexadecimal characters
	 */
	public static boolean isHexaLower(String s, int maxLength)
	{
		if( s == null || s.length() == 0 || (maxLength > 0 && s.length() > maxLength)) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > 'f' ) return false;
			if( cp > '9' && cp < 'a' ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of upper case hexadecimal characters (A-F 0-9)
	 * @param s the input string
	 * @return true if the string only contains upper case hexadecimal characters
	 */
	public static boolean isHexaUpper(String s) { return isHexaUpper(s, 0); }
	
	/**
	 * Checks if the input string is composed only of upper case hexadecimal characters (A-F 0-9)
	 * @param s the input string
	 * @param maxLength the maximum length (&lt;= 0 for unspecified)
	 * @return true if the string only contains upper case hexadecimal characters
	 */
	public static boolean isHexaUpper(String s, int maxLength)
	{
		if( s == null || s.length() == 0 || (maxLength > 0 && s.length() > maxLength)) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > 'F' ) return false;
			if( cp > '9' && cp < 'A' ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is composed only of hexadecimal characters (a-f A-F 0-9)
	 * @param s the input string
	 * @return true if the string only contains hexadecimal characters
	 */
	public static boolean isHexa(String s) { return isHexa(s, 0); }
	
	/**
	 * Checks if the input string is composed only of hexadecimal characters (a-f A-F 0-9)
	 * @param s the input string
	 * @param maxLength the maximum length (&lt;= 0 for unspecified)
	 * @return true if the string only contains hexadecimal characters
	 */
	public static boolean isHexa(String s, int maxLength)
	{
		if( s == null || s.length() == 0 || (maxLength > 0 && s.length() > maxLength) ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > 'f' ) return false;
			if( cp > '9' && cp < 'A' ) return false;
			if( cp > 'F' && cp < 'a' ) return false;
		}
		return true;
	}
	
	/**
	 * Checks if the input string is null, "" or case invariant "null"
	 * @param s the input string
	 * @return true if the string is null, "" or case invariant "null"
	 */
	public static boolean isNull(String s)
	{
		if( s == null || s.length() == 0 ) return true;
		return "null".equalsIgnoreCase(s);
	}
	
	/**
	 * Checks if the input string is a boolean (case invariant true/false 1/0)
	 * @param s the input string
	 * @return true if the string is a boolean
	 */
	public static boolean isBoolean(String s) { return isBoolean(s, false); }
	
	/**
	 * Checks if the input string is a boolean (case invariant true/false 1/0)
	 * @param s the input string
	 * @param allowYesNo allow case invariant yes/no too
	 * @return true if the string is a boolean
	 */
	public static boolean isBoolean(String s, boolean allowYesNo)
	{
		if( s == null || s.length() == 0 || s.length() > 5 ) return false;
		if( allowYesNo && ("yes".equalsIgnoreCase(s) || "no".equalsIgnoreCase(s)) ) return true;
		return "1".equals(s) || "0".equals(s) || "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s);
	}
	
	/**
	 * Checks if the input string is a boolean true (case invariant "true" or 1)
	 * @param s the input string
	 * @return true if the string is a boolean true
	 */
	public static boolean isTrue(String s) { return isTrue(s, false); }
	
	/**
	 * Checks if the input string is a boolean true (case invariant "true" or 1)
	 * @param s the input string
	 * @param allowYesNo allow case invariant "yes" too
	 * @return true if the string is a boolean true
	 */
	public static boolean isTrue(String s, boolean allowYesNo)
	{
		if( s == null || s.length() == 0 || s.length() > 4 ) return false;
		if( allowYesNo && "yes".equalsIgnoreCase(s) ) return true;
		return "1".equals(s) || "true".equalsIgnoreCase(s);
	}
	
	/**
	 * Checks if the input string is a boolean false (case invariant "false" or 1)
	 * @param s the input string
	 * @return true if the string is a boolean false
	 */
	public static boolean isFalse(String s) { return isFalse(s, false); }
	
	/**
	 * Checks if the input string is a boolean false (case invariant "false" or 1)
	 * @param s the input string
	 * @param allowYesNo allow case invariant "no" too
	 * @return true if the string is a boolean false
	 */
	public static boolean isFalse(String s, boolean allowYesNo)
	{
		if( s == null || s.length() == 0 || s.length() > 5 ) return false;
		if( allowYesNo && "no".equalsIgnoreCase(s) ) return true;
		return "0".equals(s) || "false".equalsIgnoreCase(s);
	}
	
	/**
	 * Checks if the input string contains only base64 valid characters.
	 * It does not imply that the input is valid Base64.
	 * @param s the input string
	 * @return true if the string contains only base64 valid characters
	 */
	public static boolean isBase64(String s)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		for( int i = 0; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			switch(cp)
			{
				case '\r': case '\n': case '\t': case ' ': case '+': case '/': case '=': case '-': case '_': break;
				default:
					if( cp < '0' || cp > 'z' ) return false;
					if( cp > '9' && cp < 'A' ) return false;
					if( cp > 'Z' && cp < 'a' ) return false;
			}
		}
		return true;
	}
	
	/**
	 * Checks if the input string seems to be an email address.
	 * It does not imply that the input is a valid email address: the check is loose by design.
	 * For instance a domain with a dash and no dot (<code>a@b-c</code>) or a domain starting
	 * with a dot (<code>a@.com</code>) is accepted.
	 * @param s the input string
	 * @return true if the string seems to be an email address
	 */
	public static boolean isEmailSimple(String s)
	{
		if( s == null || s.length() == 0 || s.length() > 255 ) return false;
		int at = s.indexOf('@');
		if( at < 1 || at > (s.length()-3) || at != s.lastIndexOf('@') ) return false;
		
		int i = 0;
		int cp = 0;
		
		for( ; i < at; i++ )
		{
			cp = s.codePointAt(i);
			switch(cp)
			{
				case '-': case ':': case '+': case '.': case '_': break;
				default:
					if( cp < '0' || cp > 'z' ) return false;
					if( cp > '9' && cp < 'A' ) return false;
					if( cp > 'Z' && cp < 'a' ) return false;
			}
		}
		
		for( i++; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp == '.' || cp == '-' || cp == '_' ) break;
			if( cp < '0' || cp > 'z' ) return false;
			if( cp > '9' && cp < 'A' ) return false;
			if( cp > 'Z' && cp < 'a' ) return false;
		}
		
		if( s.length() - i < 2 ) return false; // no dot or last char is dot 
		
		for( i++; i < s.length(); i++ )
		{
			cp = s.codePointAt(i);
			if( cp < '0' || cp > 'z' )
				if( cp != '.' && cp != '-' )
					return false;
			if( cp > '9' && cp < 'A' ) return false;
			if( cp > 'Z' && cp < 'a' && cp != '_' ) return false;
		}
		
		return true;
	}
	
	/**
	 * Checks if the input string seems to be an http or https URL with a host.
	 * The authority (between <code>//</code> and the first <code>/</code>, <code>?</code> or <code>#</code>)
	 * must contain a non empty host, eventually preceded by user information and followed by a numeric port.
	 * It does not imply that the input is a valid URL, and some valid URLs are refused: an IPv6 literal host
	 * (<code>http://[::1]/</code>) and any URL shorter than 10 characters (<code>http://a</code>).
	 * @param s the input string
	 * @return true if the string seems to be a URL
	 */
	public static boolean isUrlSimple(String s)
	{
		if( s == null || s.length() < 10 || s.length() > 500 ) return false;
		if( !s.startsWith("http") ) return false;
		
		int i = 4;
		if( s.charAt(i) == 's' ) i++;
		if( s.charAt(i++) != ':' ) return false;
		if( s.charAt(i++) != '/' ) return false;
		if( s.charAt(i++) != '/' ) return false;
		
		int end = i;
		while( end < s.length() && s.charAt(end) != '/' && s.charAt(end) != '?' && s.charAt(end) != '#' ) end++;
		String host = s.substring(Math.max(s.lastIndexOf('@', end - 1) + 1, i), end);
		int colon = host.indexOf(':');
		if( colon >= 0 )
		{
			String port = host.substring(colon + 1);
			if( port.length() > 0 && !isDigit(port) ) return false;
			host = host.substring(0, colon);
		}
		if( host.length() == 0 ) return false;
		
		return isComposedOf(s, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_.~()'!*:@,;/%?#&=+");
	}
	
	/**
	 * Checks if the input string seems to be a routing path
	 * @param s the input string
	 * @return true if the string seems to be a routing path
	 */
	public static boolean isPath(String s) { return isPath(s, false); }
	
	/**
	 * Checks if the input string seems to be a wildcard routing path
	 * @param s the input string
	 * @return true if the string seems to be a wildcard routing path
	 */
	public static boolean isWildcardPath(String s) { return isPath(s, true); }
	
	/**
	 * Checks if the input string has the form of an entity id: 8 hexadecimal characters, a dash, 16 hexadecimal characters
	 * @param s the input string
	 * @return true if the string has the form of an entity id
	 */
	public static boolean isId(String s) { return s != null && s.length() == 25 && s.charAt(8) == '-' && isHexa(s.substring(0, 8)) && isHexa(s.substring(9)); }
	
	/**
	 * Checks if the input string seems to be a routing path.
	 * A routing path never contains a <code>..</code> segment, which a router or a file mapping would
	 * interpret as a parent directory.
	 * @param s the input string
	 * @param allowWildcard allow wildcard characters too
	 * @return true if the string seems to be a routing path
	 */
	public static boolean isPath(String s, boolean allowWildcard)
	{
		if( s == null || s.length() == 0 ) return false;
		
		int cp = 0;
		int i = 0;
		if( allowWildcard && s.codePointAt(0) == '!' ) i = 1;
		int segment = i;
		for( ; i < s.length(); i++ )
		{
			// a segment made of exactly two dots is a parent directory reference
			if( s.charAt(i) == '/' ) segment = i + 1;
			else if( i == segment + 1 && s.charAt(i) == '.' && s.charAt(segment) == '.' && (i + 1 == s.length() || s.charAt(i + 1) == '/') )
				return false;
			
			cp = s.codePointAt(i);
			if( cp < '.' || cp > 'z' )
			{
				if( cp != '-' && cp != ' ' && !(allowWildcard && (cp == '+' || cp == '*' || cp == '#')) )
					return false;
			}
			else if( cp > '9' && cp < 'A' )
			{
				if( cp != ':' )
					return false;
			}
			else if( cp > 'Z' && cp < 'a' )
			{
				if( cp != '_' )
					return false;
			}
		}
		return true;
	}
	
	/**
	 * Simple ASCII case-invariant equality.
	 * Only characters from A to Z are compared in case-insensitive manner.
	 * @param a the first input string
	 * @param b the second input string
	 * @return true if both string and are equal in the ASCII range.
	 */
	public static boolean equalsIgnoreCase(String a, String b)
	{
		if( a == null || b == null || a.length() != b.length() ) return false;
		
		for( int i = 0; i < a.length(); i++ )
		{
			int ca = a.codePointAt(i);
			int cb = b.codePointAt(i);
			
			if( ca == cb || 
				(ca >= 'a' && ca <= 'z' && ca == (cb+32)) || // convert bb to lower
				(ca >= 'A' && ca <= 'Z' && ca == (cb-32)) // convert bb to upper
				)
				continue;
			return false;
		}
		return true;
	}
	
	/**
	 * Encodes a text as a URL component, RFC 3986: the unreserved characters (letters, digits, '-', '.', '_' and '~')
	 * are kept, every other character is written as the UTF-8 bytes of its code point, each byte as '%' followed by
	 * two uppercase hex digits. A space is "%20", never "+". This is the encoding of a query name or value, and of
	 * one path segment (a '/' is encoded too).
	 * @param value the text, null giving an empty text
	 * @return the encoded text
	 */
	public static String urlEncode(String value)
	{
		if( value == null ) return "";
		StringBuilder encoded = new StringBuilder();
		for( byte b : value.getBytes(StandardCharsets.UTF_8) )
		{
			int c = b & 0xFF;
			if( (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~' )
				encoded.append((char) c);
			else
				encoded.append('%').append("0123456789ABCDEF".charAt(c >>> 4)).append("0123456789ABCDEF".charAt(c & 0x0F));
		}
		return encoded.toString();
	}
	
	/**
	 * Returns a hex string representation of the input data
	 * @param data the input data
	 * @return upper case continuous hex string
	 */
	public static String toHex(byte[] data) { return toHexUpper(data); }
	
	/**
	 * Returns a hex string representation of the input data
	 * @param data the input data
	 * @return lower case continuous hex string
	 */
	public static String toHexLower(byte[] data)
	{
		return encodeHex(data, "0123456789abcdef");
	}
	
	/**
	 * Returns a hex string representation of the input data
	 * @param data the input data
	 * @return upper case continuous hex string
	 */
	public static String toHexUpper(byte[] data)
	{
		return encodeHex(data, "0123456789ABCDEF");
	}
	
	/**
	 * Returns a hex string representation of the input data with the given digits
	 * @param data the input data
	 * @param digits the 16 hex digits, in order
	 * @return continuous hex string
	 */
	private static String encodeHex(byte[] data, String digits)
	{
		char[] hex = new char[data.length * 2];
		for( int i = 0; i < data.length; i++ )
		{
			hex[i * 2] = digits.charAt((data[i] >>> 4) & 0x0F);
			hex[i * 2 + 1] = digits.charAt(data[i] & 0x0F);
		}
		return new String(hex);
	}
	
	/**
	 * Returns the binary representation of the hex string data.
	 * If the number of hex digits is not even, a leading zero is assumed.
	 * @param hex data in hex format
	 * @return the decoded data
	 */
	public static byte[] fromHex(String data)
	{
		if( data == null || data.isBlank() ) return new byte[0];
		byte[] result = new byte[data.length() % 2 == 0 ? data.length()/2 : data.length()/2+1];
		
		int offset = 0;
		if( data.length() % 2 == 1 )
		{
			result[0] = (byte) Integer.parseInt(data.substring(0, 1), 16);
			offset = 1;
		}
		
		for( int i = 0; i + offset < data.length(); i += 2 )
			result[i / 2 + offset] = (byte) Integer.parseInt(data.substring(i + offset, i + offset + 2), 16);
		
		return result;
	}
	
	/**
	 * Performs a substring with positive or negatives indices.
	 * @param text the input text. If null, an empty string is returned.
	 * @param start the start index. If positive or zero, it starts from the beginning, if negative, it starts from the end. 
	 * 		If the index is positive and larger than the size of the text, an empty result is returned. 
	 * 		If the index is negative and larger than the size of the text, it starts at the beginning if the text.
	 * @param end the end index. If positive, it counts form the beginning, if zero or negative, it counts from the end.
	 * 		If the index is positive and larger than the size of the text, it ends at the end of the text.
	 * 		If the index is negative and larger than the size of the text, an empty result is returned.
	 * 		If the index (in absolute position) is before the start, an empty result is returned.
	 * @return the substring (never null)
	 */
	public static String substring(String text, int start, int end)
	{
		if( text == null || text.isEmpty() ) return "";
		
		int len = text.length();
		
		if (start < 0) start = len + start;
		if (start < 0) start = 0;
		if (start >= len) return "";
		
		if (end <= 0) end = len + end;
		if (end < 0) return "";
		if (end > len) end = len;
		
		if (end <= start) return "";
		return text.substring(start, end);
	}
	
	/**
	 * Compresses some text using zip deflate
	 * @param text the input text
	 * @return the compressed text
	 * @throws Exception if anything wrong happens
	 */
	public static byte[] compress(String text) throws Exception
	{
		Deflater deflater = new Deflater();
		deflater.setInput(text.getBytes("UTF-8"));
		deflater.finish();
		
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] tmp = new byte[1024];
		while( !deflater.finished() )
		{
		    int n = deflater.deflate(tmp);
		    out.write(tmp, 0, n);
		}
		deflater.end();
		
		return out.toByteArray();
	}
	
	/**
	 * Deompresses some text using zip inflate
	 * @param zip the input compressed data
	 * @return the decompressed text
	 * @throws Exception if anything wrong happens
	 */
	public static String decompress(byte[] zip) throws Exception
	{
		Inflater inflater = new Inflater();
		inflater.setInput(zip);
		
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] tmp = new byte[1024];
		try
		{
			while( !inflater.finished() )
			{
				int n = inflater.inflate(tmp);
				// empty or truncated input: no more data will come
				if( n == 0 && !inflater.finished() && (inflater.needsInput() || inflater.needsDictionary()) )
					throw new DataFormatException("Incomplete deflate data");
				out.write(tmp, 0, n);
			}
		}
		finally
		{
			inflater.end();
		}
		
		return out.toString("UTF-8");
	}
}
