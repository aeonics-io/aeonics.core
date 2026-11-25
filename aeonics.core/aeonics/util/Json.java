package aeonics.util;

import java.util.HashMap;
import java.util.Map;

import aeonics.data.Data;

/**
 * Fault tolerant JSON encoder/decoder
 */
public class Json 
{
	private Json() { /* no instances */ }
	
	/**
	 * Encodes the specified object in JSON.
	 * The object is first wrapped in a data structure then converted <code>toString()</code>.
	 * @see Data
	 * @param object the object to convert to JSON
	 * @return a JSON string representation of the object
	 */
	public static String encode(Object object) { return encode(Data.of(object)); }
	
	/**
	 * Encodes the specified object in JSON.
	 * The object is first {@link Exportable#export()} then converted <code>toString()</code>.
	 * @param exportable the object to convert to JSON
	 * @return a JSON string representation of the object
	 */
	public static String encode(Exportable exportable) { return exportable == null ? "null" : encode(exportable.export()); }
	
	/**
	 * Encodes the specified object in JSON.
	 * The object converted <code>toString()</code>.
	 * @param data the object to convert to JSON
	 * @return a JSON string representation of the object
	 */
	public static String encode(Data data) { return data == null ? "null" : data.toString(); }
	
	/**
	 * Escapes special characters for JSON output
	 * @param s the text to escape
	 * @return the escaped text
	 */
	public static String escape(final String s)
	{
		if( s == null ) return null;
		
		// first loop to check if there are chars to escape

		int i = 0;
	    for( ; i < s.length(); i++ )
	    {
	        char c = s.charAt(i);
	        if( c < 0x20 || c > 0x7E || c == 0x5C || c == 0x22 ) break;
	    }
	    if( i == s.length() ) return s;
	    
	    // second loop if there were escape characters
	    
		StringBuilder e = new StringBuilder(s.length());
		e.append(s, 0, i);
		
		boolean binary = false;
		for( ; i < s.length(); i++ )
		{
			int cp = s.codePointAt(i);
			if( Character.isSupplementaryCodePoint(cp) )
			{
				String unicode = "0000" + Integer.toString(Character.highSurrogate(cp), 16);
				e.append("\\u");
				for( int u = 4; u > 0; u-- )
					e.append(unicode.charAt(unicode.length()-u));
				
				unicode = "0000" + Integer.toString(Character.lowSurrogate(cp), 16);
				e.append("\\u");
				for( int u = 4; u > 0; u-- )
					e.append(unicode.charAt(unicode.length()-u));
				
				i++; // because the codePointAt eats 2 in case of supplementary
				continue;
			}
			
			switch(cp)
			{
				case '\\':
				case '"':
					e.append('\\');
					e.appendCodePoint(cp);
					break;
				case '\b': e.append("\\b"); binary = true; break;
				case '\f': e.append("\\f"); binary = true; break;
				case '\n': e.append("\\n"); break;
				case '\r': e.append("\\r"); break;
				case '\t': e.append("\\t"); break;
				default:
					if( binary || cp <= 0x1F || cp == 0x7F || cp >= 0xF5 || cp == 0xC0 || cp == 0xC1 || (cp >= 0x80 && cp <= 0xBF))
					{
						// definately not utf8
						String unicode = "0000" + Integer.toString(cp, 16);
						e.append("\\u");
						for( int u = 4; u > 0; u-- )
							e.append(unicode.charAt(unicode.length()-u));
						 binary = true;
					}
					else if( cp <= 0x7E ) // ascii
						e.appendCodePoint(cp);
					else
					{
						// maybe utf8
						int utf8chars = 0;
						int cp2 = 0;
						if( (cp & 0xF8) == 0xF0 ) { utf8chars = 3; cp2 = cp & 0x07; }
						else if( (cp & 0xF0) == 0xE0 ) { utf8chars = 2; cp2 = cp & 0x0F; }
						else if( (cp & 0xE0) == 0xC0 ) { utf8chars = 1; cp2 = cp & 0x1F; }
						else
						{
							String unicode = "0000" + Integer.toString(cp, 16);
							e.append("\\u");
							for( int u = 4; u > 0; u-- )
								e.append(unicode.charAt(unicode.length()-u));
							binary = true;
							break;
						}
						
						if( i + utf8chars >= s.length() )
						{
							String unicode = "0000" + Integer.toString(cp, 16);
							e.append("\\u");
							for( int u = 4; u > 0; u-- )
								e.append(unicode.charAt(unicode.length()-u));
						}
						else
						{
							boolean isValid = true;
							for( int j = 1; j <= utf8chars && j+i < s.length(); j++ )
							{
								cp = s.codePointAt(i+j);
								if( cp < 0x80 || cp > 0xBF ) isValid = false; /* expected low surrogate but not found */
								cp2 <<= 6;
								cp2 |= cp & 0x3F;
							}
							
							if( !isValid ) cp2 = s.codePointAt(i);
							else i += utf8chars;
							
							if( cp2 > 0xFFFF ) // must split on 2 unicode chars
							{
								cp2 -= 0x10000;
								
								String unicode = "0000" + Integer.toString(0xD800 | ((cp2 >> 10) & 0x3FF), 16);
								e.append("\\u");
								for( int u = 4; u > 0; u-- )
									e.append(unicode.charAt(unicode.length()-u));
								
								unicode = "0000" + Integer.toString(0xDC00 | (cp2 & 0x3FF), 16);
								e.append("\\u");
								for( int u = 4; u > 0; u-- )
									e.append(unicode.charAt(unicode.length()-u));
							}
							else
							{
								String unicode = "0000" + Integer.toString(cp2, 16);
								e.append("\\u");
								for( int u = 4; u > 0; u-- )
									e.append(unicode.charAt(unicode.length()-u));
							}
						}
					}
			}
		}
		
		return e.toString();
	}

	/**
	 * Unescapes special characters from encoded JSON input
	 * @param s the text to unescape
	 * @return the unescaped text
	 */
	public static String unescape(final String s)
	{
		if( s == null ) return s;
		if( s.indexOf('\\') < 0 ) return s;
		
		char[] u = new char[s.length()];
		int size = 0;
		char b = 0;
		
		for( int i = 0; i < u.length; i++ )
		{
			b = s.charAt(i);
			if( b == '\\' )
			{
				i++;
				if( i >= u.length ) { u[size++] = b; break; } // trailing backslash
				b = s.charAt(i);
				
				switch(b)
				{
					case '\\': u[size++] = '\\'; break;
					case 'n':  u[size++] = '\n'; break;
					case 'r':  u[size++] = '\r'; break;
					case 't':  u[size++] = '\t'; break;
					case 'f':  u[size++] = '\f'; break;
					case 'b':  u[size++] = '\b'; break;
					case '"':  u[size++] = '"'; break;
					case '\'': u[size++] = '\''; break;
					case '/':  u[size++] = '/'; break;
					
					case 'u': // unicode escape: exactly four hex digits, otherwise kept as is
						if( i + 4 < u.length )
						{
							int c = 0;
							for( int h = 1; h <= 4 && c >= 0; h++ )
							{
								char x = s.charAt(i+h);
								int digit = x >= '0' && x <= '9' ? x - '0' : x >= 'a' && x <= 'f' ? x - 'a' + 10 : x >= 'A' && x <= 'F' ? x - 'A' + 10 : -1;
								c = digit < 0 ? -1 : (c << 4) | digit;
							}
							if( c >= 0 )
							{
								u[size++] = (char) c;
								i += 4;
								break;
							}
						}
						// fall through
						
					default: // unknown escape sequence, so keep it as is
						u[size++] = '\\';
						u[size++] = b;
				}
			}
			else
				u[size++] = b;
		}
		
		return new String(u, 0, size);
	}

	/**
	 * Decodes the input json into a data structure.
	 * <p>Valid JSON is read as RFC 8259 defines it, and malformed input is read leniently: an unparseable token is a
	 * string, a missing object value or array element is null, an unquoted <code>null</code> key is the empty key,
	 * an unterminated comment or container ends at the end of the input, and <code>=</code> and <code>;</code> act
	 * as <code>:</code> and <code>,</code>. A number beyond the range of a double is kept as its text.</p>
	 * @param json the input text
	 * @return the parsed data, empty when the input is null or blank
	 * @throws IllegalArgumentException if the input nests deeper than {@link #MAX_DEPTH} levels, or uses a container as an object key
	 */
	public static Data decode(String json)
	{
		if( json == null ) return Data.empty();
		return Decoder.parse(json, new Decoder.State());
	}
	
	/**
	 * The maximum nesting of maps and lists the decoder reads; deeper input is refused
	 */
	public static final int MAX_DEPTH = 512;
	
	private static class Decoder
	{
		private static class State
		{
			int mark, i, length, depth = 0;
			/** the number of entry separators (<code>,</code> or <code>;</code>) in the last separators read */
			int entries = 0;
		}
			
		private enum Mode
		{
			ARRAY,
			MAP,
			END,
			UNQUOTED,
			DOUBLEQUOTED,
			SINGLEQUOTED,
			EOF,
			COMMENTBLOCK,
			COMMENTLINE
		}
			
		private static Data parse(String data, State state)
		{
			state.length = data.length();
			
			while( true )
			{
				switch(whatIsNext(data, state))
				{
					case ARRAY: return parseArray(data, state);
					case MAP: return parseMap(data, state);
					case END: // cannot parse this, assume all is a unquoted literal
						return Data.of(data);
					case UNQUOTED: return Data.of(rawValueFromUnquoted(parseUnQuoted(data, state)));
					case SINGLEQUOTED: return Data.of(parseSingleQuoted(data, state));
					case DOUBLEQUOTED: return Data.of(parseDoubleQuoted(data, state));
					case EOF: return Data.empty();
					case COMMENTBLOCK: skipCommentBlock(data, state); break;
					case COMMENTLINE: skipCommentLine(data, state); break;
				}
			}
		}
		
		private static Mode whatIsNext(String data, State state)
		{
			char b = 0;
			state.entries = 0;
			
			// eat whitespaces and separators: '=' acts as ':' and ';' acts as ','
			// every character that ends an unquoted token must be consumed here or below,
			// otherwise the unquoted token is empty and the input never advances
			for( ; state.i < state.length ; state.i++ )
			{
				b = data.charAt(state.i);
				if( b == ',' || b == ';' ) state.entries++;
				else if( b != ' ' && b != '\t' && b != '\r' && b != '\n' && b != ':' && b != '=' ) break;
			}
			
			if( state.i >= state.length ) return Mode.EOF;
			
			switch(b)
			{
				case '\'': state.mark = ++state.i; return Mode.SINGLEQUOTED;
				case '"': state.mark = ++state.i; return Mode.DOUBLEQUOTED;
				case '[': state.mark = ++state.i; return Mode.ARRAY;
				case '{': state.mark = ++state.i; return Mode.MAP;
				case '}': case ']': state.mark = ++state.i; return Mode.END;
				case '/':
				{
					if( state.i < state.length-1 )
					{
						b = data.charAt(state.i+1);
						if( b == '/' ) { state.i += 2; return Mode.COMMENTLINE; }
						if( b == '*' ) { state.i += 2; return Mode.COMMENTBLOCK; }
					}
					// fall through
				}
				default: state.mark = state.i; return Mode.UNQUOTED;
			}
		}
		
		private static String parseSingleQuoted(String data, State state)
		{
			char b = 0;
			boolean needUnescape = false;
			
			for( ; state.i < state.length; state.i++ )
			{
				b = data.charAt(state.i);
				if( b == '\\' && state.i + 1 < state.length ) { needUnescape = true; state.i++; }
				else if( b == '\'' )
				{
					String value = data.substring(state.mark, state.i);
					state.mark = ++state.i;
					return (needUnescape ? unescape(value) : value);
				}
			}
			
			String value = data.substring(state.mark, state.i);
			state.mark = ++state.i;
			return (needUnescape ? unescape(value) : value);
		}
		
		private static String parseDoubleQuoted(String data, State state)
		{
			char b = 0;
			boolean needUnescape = false;
			
			for( ; state.i < state.length; state.i++ )
			{
				b = data.charAt(state.i);
				if( b == '\\' && state.i + 1 < state.length ) { needUnescape = true; state.i++; }
				else if( b == '"' )
				{
					String value = data.substring(state.mark, state.i);
					state.mark = ++state.i;
					return (needUnescape ? unescape(value) : value);
				}
			}
			
			String value = data.substring(state.mark, state.i);
			state.mark = ++state.i;
			return (needUnescape ? unescape(value) : value);
		}
		
		private static String parseUnQuoted(String data, State state)
		{
			char b = 0;
			boolean needUnescape = false;
			
			for( ; state.i < state.length; state.i++ )
			{
				b = data.charAt(state.i);
				if( b == '\\' && state.i + 1 < state.length ) { needUnescape = true; state.i++; }
				else if( b == ' ' || b == '{' || b == '}' || b == '[' || b == ']' || b == ',' || b == ';' || b == ':' || b == '=' || b == '\t' || b == '\r' || b == '\n' )
				{
					String value = data.substring(state.mark, state.i);
					if( needUnescape ) return unescape(value);
					else return value;
				}
			}
			
			String value = data.substring(state.mark, state.i);
			if( needUnescape ) return unescape(value);
			else return value;
		}
		
		private static Object rawValueFromUnquoted(String value)
		{
			if( value.length() == 4 && value.equals("null") ) return null;
			else if( value.length() == 5 && value.equals("false") ) return false;
			else if( value.length() == 4 && value.equals("true") ) return true;
			else return number(value);
		}
		
		/**
		 * Reads a number: an optional sign, digits with an optional decimal point (<code>01</code>, <code>.5</code> and
		 * <code>1.</code> are accepted), and an optional signed exponent. An integer beyond the range of a long, or any
		 * number with a fraction or an exponent, is a double.
		 * @param value the token
		 * @return the number, or the token itself when it is not a number or does not fit in a double
		 */
		private static Object number(String value)
		{
			int i = 0, length = value.length();
			if( i < length && (value.charAt(i) == '+' || value.charAt(i) == '-') ) i++;
			int digits = 0;
			for( ; i < length && value.charAt(i) >= '0' && value.charAt(i) <= '9'; i++ ) digits++;
			boolean integer = true;
			if( i < length && value.charAt(i) == '.' )
			{
				integer = false;
				for( i++; i < length && value.charAt(i) >= '0' && value.charAt(i) <= '9'; i++ ) digits++;
			}
			if( digits == 0 ) return value;
			if( i < length && (value.charAt(i) == 'e' || value.charAt(i) == 'E') )
			{
				integer = false;
				i++;
				if( i < length && (value.charAt(i) == '+' || value.charAt(i) == '-') ) i++;
				int exponent = 0;
				for( ; i < length && value.charAt(i) >= '0' && value.charAt(i) <= '9'; i++ ) exponent++;
				if( exponent == 0 ) return value;
			}
			if( i < length ) return value;
			
			// a long holds every integer of up to 18 digits, 19-digit ones are tried, longer ones are doubles
			if( integer && digits <= 19 )
			{
				try { return Long.parseLong(value); }
				catch(NumberFormatException e) { /* beyond the range of a long */ }
			}
			double d = Double.parseDouble(value);
			return Double.isFinite(d) ? (Object) d : value;
		}
		
		private static Data parseMap(String data, State state)
		{
			if( ++state.depth > MAX_DEPTH ) throw new IllegalArgumentException("Nesting deeper than " + MAX_DEPTH + " levels");
			Map<String, Object> map = new HashMap<String, Object>();
			
			String key = null;
			while( true )
			{
				Mode next = whatIsNext(data, state);
				// a key followed by an entry separator or the end of the container has no value
				if( key != null && (state.entries > 0 || next == Mode.END || next == Mode.EOF) )
				{
					map.put(key, null);
					key = null;
				}
				
				switch(next)
				{
					case EOF:
					case END: state.depth--; return Data.of(map);
					case ARRAY:
						if( key == null ) throw new IllegalArgumentException("Array cannot be used as Object key");
						map.put(key, parseArray(data, state));
						key = null;
						break;
					case MAP:
						if( key == null ) throw new IllegalArgumentException("Object cannot be used as Object key");
						map.put(key, parseMap(data, state));
						key = null;
						break;
					case UNQUOTED:
						if( key == null )
						{
							// an unquoted null key is the empty key
							key = parseUnQuoted(data, state);
							if( key.length() == 4 && key.equals("null") ) key = "";
						}
						else
						{
							map.put(key, rawValueFromUnquoted(parseUnQuoted(data, state)));
							key = null;
						}
						break;
					case SINGLEQUOTED:
						if( key == null ) key = parseSingleQuoted(data, state);
						else
						{
							map.put(key, parseSingleQuoted(data, state));
							key = null;
						}
						break;
					case DOUBLEQUOTED:
						if( key == null ) key = parseDoubleQuoted(data, state);
						else
						{
							map.put(key, parseDoubleQuoted(data, state));
							key = null;
						}
						break;
					case COMMENTBLOCK: skipCommentBlock(data, state); break;
					case COMMENTLINE: skipCommentLine(data, state); break;
				}
			}
		}
		
		private static Data parseArray(String data, State state)
		{
			if( ++state.depth > MAX_DEPTH ) throw new IllegalArgumentException("Nesting deeper than " + MAX_DEPTH + " levels");
			Data array = Data.list();
			
			// entry separators read since the last element: one is expected between two elements,
			// each extra one is a missing element, a trailing one before the end is tolerated
			int separators = 0;
			while( true )
			{
				Mode next = whatIsNext(data, state);
				separators += state.entries;
				if( next == Mode.END || next == Mode.EOF )
				{
					for( int missing = separators - 1; missing > 0; missing-- ) array.add((Object) null);
					state.depth--;
					return array;
				}
				if( next != Mode.COMMENTBLOCK && next != Mode.COMMENTLINE )
				{
					for( int missing = array.size() > 0 ? separators - 1 : separators; missing > 0; missing-- ) array.add((Object) null);
					separators = 0;
				}
				
				switch(next)
				{
					case ARRAY:        array.add(parseArray(data, state));        break;
					case MAP:          array.add(parseMap(data, state));          break;
					case UNQUOTED:     array.add(rawValueFromUnquoted(parseUnQuoted(data, state)));     break;
					case SINGLEQUOTED: array.add(parseSingleQuoted(data, state)); break;
					case DOUBLEQUOTED: array.add(parseDoubleQuoted(data, state)); break;
					case COMMENTBLOCK: skipCommentBlock(data, state);             break;
					case COMMENTLINE:  skipCommentLine(data, state);              break;
					default: break;
				}
			}
		}
		
		private static void skipCommentBlock(String data, State state)
		{
			for( ; state.i < state.length-1; state.i++ )
			{
				if( data.charAt(state.i) == '*' && data.charAt(state.i+1) == '/' )
				{
					state.i += 2;
					return;
				}
			}
			// unterminated: the comment ends the input
			state.i = state.length;
		}
		
		private static void skipCommentLine(String data, State state)
		{
			char b = 0;
			for( ; state.i < state.length; state.i++ )
			{
				b = data.charAt(state.i);
				if( b == '\r' || b == '\n' ) { state.i++; return; }
			}
		}
	}
}
