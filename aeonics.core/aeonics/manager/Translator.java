package aeonics.manager;

import java.util.Map;

import aeonics.data.Data;

/**
 * Manages the translation of text intented for end-users.
 * The availability of any language depends on the implementation, however it is recommended to always provide english ('en').
 * 
 * <p>A language code is two lowercase ASCII letters (ISO-639). A <code>null</code> language means the current language
 * (for the {@link #language(String)} setter: the default language of the implementation), and any other value is refused with an {@link IllegalArgumentException}, in every method that takes a language.</p>
 * 
 * <p>A missing translation (a key unknown in the requested language) is the empty string and is logged so that it can be identified:
 * there is no fallback to another language.</p>
 */
public abstract class Translator extends Manager.Type
{
	/**
	 * Hardcoded manager type
	 */
	public final Class<? extends Manager.Type> manager() { return Translator.class; }
	
	/**
	 * Returns the current active instance of this manager type.
	 * @return the current active instance of this manager type
	 */
	public static Translator get() { return Manager.of(Translator.class); }
	
	/**
	 * Sets the current language
	 * @param language the ISO-639 (2 letter) language code, or null to reset the current language to the default language of the implementation
	 * @throws IllegalArgumentException if the language is not null nor two lowercase ASCII letters
	 */
	public abstract void language(String language);
	
	/**
	 * Returns the current language
	 * @return the current language
	 */
	public abstract String language();
	
	/**
	 * Gets the translation of the specified key in the current language.
	 * @see #language()
	 * @param key the translation key
	 * @return the translated text, or the empty string if it is missing
	 */
	public String get(String key) { return get(key, language()); }
	
	/**
	 * Gets the translation of the specified key in the specified language.
	 * A translation that does not exist in the specified language is the empty string and is logged, there is no fallback to another language.
	 * @param key the translation key
	 * @param language the ISO-639 (2 letter) language code, or null for the current language
	 * @return the translated text, or the empty string if it is missing
	 * @throws IllegalArgumentException if the language is not null nor two lowercase ASCII letters
	 */
	public abstract String get(String key, String language);
	
	/**
	 * Sets the translation of the specified key in the specified language.
	 * @param key the translation key
	 * @param text the translated text
	 * @param language the ISO-639 (2 letter) language code, or null for the current language
	 * @throws IllegalArgumentException if the language is not null nor two lowercase ASCII letters
	 */
	public abstract void set(String key, String text, String language);
	
	/**
	 * Sets the translation of the specified keys in the specified language.
	 * @param keys the translated key-value pairs
	 * @param language the ISO-639 (2 letter) language code, or null for the current language
	 * @throws IllegalArgumentException if the language is not null nor two lowercase ASCII letters
	 */
	public void set(Data keys, String language)
	{
		if( keys == null || keys.size() == 0 ) return;
		if( !keys.isMap() ) throw new IllegalArgumentException("Invalid input data");
		
		for( Map.Entry<String, Data> entry : keys.entrySet() )
			set(entry.getKey(), entry.getValue().asString(), language);
	}
	
	/**
	 * Clears all translations in the specified language
	 * @param language the ISO-639 (2 letter) language code, or null for the current language
	 * @throws IllegalArgumentException if the language is not null nor two lowercase ASCII letters
	 */
	public abstract void clear(String language);
	
	/**
	 * Clears all translations in all languages
	 */
	public abstract void clear();
}
