package io.mosip.idrepository.bootstrap;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import io.mosip.idrepository.core.bootstrap.ContextClassLoaderHolder;

/**
 * Classpath filter that isolates {@code kernel-auth-adapter} from the Spring Boot 4 application.
 * <p>
 * The MOSIP kernel-auth fat JAR shades Spring 5, Jackson, AspectJ, Logback, and Log4j. If those
 * types load from kernel-auth while the service uses Spring Framework 7, runtime failures such as
 * {@code NoSuchMethodError: HttpHeaders.get(Object)} occur in {@code SelfTokenRestInterceptor} and
 * {@code AuthFilter}. This loader keeps kernel-auth available only for {@code io.mosip.kernel.auth.*}
 * and forces all shaded packages to resolve from primary application JARs.
 * </p>
 *
 * <h2>Loader topology</h2>
 * <pre>
 * PlatformClassLoader (JDK)
 *   └── KernelAuthSpringFactoriesFilteringClassLoader  ← primary app jars (no kernel-auth)
 *         └── KernelAuthOnlyClassLoader                ← kernel-auth-adapter jar only
 * </pre>
 *
 * <h2>Class resolution rules</h2>
 * <table>
 *   <caption>{@link #loadClass(String, boolean)} delegation</caption>
 *   <tr><th>Package / type</th><th>Source</th></tr>
 *   <tr><td>{@code java.*}, JDK {@code javax.xml.*} (API), {@code sun.*}, …</td><td>Platform parent</td></tr>
 *   <tr><td>{@code org.springframework.*}, shaded Jackson/Logback/Log4j/AspectJ</td><td>Primary URLs only (never kernel-auth)</td></tr>
 *   <tr><td>{@code io.mosip.kernel.auth.*}</td><td>Primary shadow class if present, else kernel-auth child loader</td></tr>
 *   <tr><td>All other application types</td><td>Primary URLs, then platform parent</td></tr>
 *   <tr><td>JAXB runtime ({@code org.glassfish.jaxb.*}, {@code com.sun.xml.bind.*})</td><td>Primary (not JDK platform)</td></tr>
 * </table>
 *
 * <h2>Resource filtering</h2>
 * <ul>
 *   <li>{@code META-INF/spring.factories} and {@code META-INF/spring/*} from kernel-auth are dropped</li>
 *   <li>{@code META-INF/spring.factories} from {@code springdoc-openapi} is dropped to avoid duplicate OpenAPI auto-config</li>
 *   <li>{@code META-INF/services/*} from kernel-auth is excluded (SPI conflicts)</li>
 *   <li>{@link #getResources(String)} results are cached per resource name (classpath is fixed after
 *       {@link #install}); disables with {@code -Didrepo.classloader.resources.cache=false}</li>
 * </ul>
 *
 * <h2>Installation</h2>
 * <p>
 * {@link #install(ClassLoader)} parses {@code java.class.path}, locates the entry whose path contains
 * {@code kernel-auth-adapter}, builds primary URL array from all other entries, registers as parallel-capable,
 * and stores the instance in {@link ContextClassLoaderHolder} and the current thread’s context class loader.
 * </p>
 *
 * @see IdRepositoryLauncher
 * @see io.mosip.idrepository.core.bootstrap.ContextClassLoaderRunnable
 * @see io.mosip.idrepository.config.IdRepoKernelAuthHelperConfig
 */
public final class KernelAuthSpringFactoriesFilteringClassLoader extends URLClassLoader {

	private static final String SPRING_METADATA_PREFIX = "META-INF/spring/";

	private static final String SPRING_FACTORIES = "META-INF/spring.factories";

	private static final String KERNEL_AUTH_ADAPTER = "kernel-auth-adapter";

	private static final Pattern CLASSPATH_SEPARATOR = Pattern.compile(Pattern.quote(File.pathSeparator));

	/** System property; {@code false} disables {@link #getResources(String)} caching (default on). */
	static final String RESOURCES_CACHE_PROPERTY = "idrepo.classloader.resources.cache";

	/** Child loader that reads only the kernel-auth JAR; parent is this filtering loader. */
	private final ClassLoader kernelAuthLoader;

	/**
	 * Immutable per-name results of {@link #resolveResources(String)}. Safe because this loader's
	 * URLs never change after construction.
	 */
	private final ConcurrentHashMap<String, List<URL>> resourcesCache = new ConcurrentHashMap<>();

	static {
		ClassLoader.registerAsParallelCapable();
	}

	/**
	 * @param primaryUrls      classpath entries excluding isolated JARs
	 * @param isolatedJarUrls  URLs for the isolated JARs
	 * @param parent           typically {@link ClassLoader#getPlatformClassLoader()}
	 */
	private KernelAuthSpringFactoriesFilteringClassLoader(URL[] primaryUrls, URL[] isolatedJarUrls, ClassLoader parent) {
		super(primaryUrls, parent);
		this.kernelAuthLoader = new KernelAuthOnlyClassLoader(isolatedJarUrls, this);
	}

	/**
	 * Creates or reuses the filtering class loader and publishes it as the application loader.
	 * <p>
	 * Idempotent: if {@code parent} is already a {@code KernelAuthSpringFactoriesFilteringClassLoader},
	 * updates {@link ContextClassLoaderHolder} and the thread context loader and returns the same instance.
	 * </p>
	 *
	 * @param parent unused when creating anew (platform loader is used); may be an existing filter instance
	 * @return installed filtering class loader
	 * @throws IllegalStateException if {@code java.class.path} is empty, kernel-auth JAR is missing, or I/O fails
	 */
	public static ClassLoader install(ClassLoader parent) {
		if (parent instanceof KernelAuthSpringFactoriesFilteringClassLoader filtering) {
			ContextClassLoaderHolder.set(filtering);
			Thread.currentThread().setContextClassLoader(filtering);
			return filtering;
		}
		try {
			KernelAuthSpringFactoriesFilteringClassLoader filtering = create(parent);
			ContextClassLoaderHolder.set(filtering);
			Thread.currentThread().setContextClassLoader(filtering);
			return filtering;
		}
		catch (IOException ex) {
			throw new IllegalStateException("Failed to install kernel-auth classpath filter", ex);
		}
	}

	/**
	 * Splits {@code java.class.path} into primary application URLs and the isolated JAR URLs.
	 *
	 * @param parent ignored; platform class loader is always used as parent
	 * @return new filtering loader instance
	 * @throws IOException if classpath is empty or isolated JAR entries are not found
	 */
	private static KernelAuthSpringFactoriesFilteringClassLoader create(ClassLoader parent) throws IOException {
		List<URL> primaryUrls = new ArrayList<>();
		List<URL> isolatedUrls = new ArrayList<>();
		if (parent instanceof URLClassLoader urlClassLoader) {
			for (URL url : urlClassLoader.getURLs()) {
				String entry = url.toExternalForm();
				if (isIsolatedClasspathEntry(entry)) {
					isolatedUrls.add(url);
					continue;
				}
				primaryUrls.add(url);
			}
		}
		if (isolatedUrls.isEmpty()) {
			primaryUrls.clear();
			String classpath = System.getProperty("java.class.path");
			if (classpath == null || classpath.isBlank()) {
				throw new IOException("java.class.path is empty");
			}
			for (String entry : CLASSPATH_SEPARATOR.split(classpath)) {
				if (entry.isBlank()) {
					continue;
				}
				if (isIsolatedClasspathEntry(entry)) {
					isolatedUrls.add(Path.of(entry).toUri().toURL());
					continue;
				}
				primaryUrls.add(Path.of(entry).toUri().toURL());
			}
		}
		if (isolatedUrls.isEmpty()) {
			throw new IOException("Isolated JARs (kernel-auth-adapter or biosdk-client-jar-with-dependencies) not found on java.class.path or parent URLClassLoader");
		}
		return new KernelAuthSpringFactoriesFilteringClassLoader(primaryUrls.toArray(URL[]::new), isolatedUrls.toArray(URL[]::new),
				ClassLoader.getPlatformClassLoader());
	}

	/**
	 * Loads a class with kernel-auth / shaded-package rules (parallel-capable, synchronized per name).
	 *
	 * @param name    binary class name
	 * @param resolve whether to resolve the class
	 * @return loaded class
	 * @throws ClassNotFoundException if the class cannot be resolved on any delegate
	 */
	@Override
	protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
		synchronized (getClassLoadingLock(name)) {
			Class<?> loaded = findLoadedClass(name);
			if (loaded != null) {
				if (resolve) {
					resolveClass(loaded);
				}
				return loaded;
			}
			Class<?> clazz = loadClassDelegate(name);
			if (resolve) {
				resolveClass(clazz);
			}
			return clazz;
		}
	}

	/**
	 * Core delegation: platform → shaded-on-primary → primary → isolated → parent.
	 *
	 * @param name binary class name
	 * @return resolved class
	 * @throws ClassNotFoundException when no delegate can load the name
	 */
	private Class<?> loadClassDelegate(String name) throws ClassNotFoundException {
		if (isPlatformClass(name)) {
			return getParent().loadClass(name);
		}
		if (isKernelAuthShadedPackage(name)) {
			return findClass(name);
		}
		try {
			return findClass(name);
		}
		catch (ClassNotFoundException ex) {
			try {
				return loadIsolatedClass(name);
			}
			catch (ClassNotFoundException ex2) {
				return getParent().loadClass(name);
			}
		}
	}

	/**
	 * Delegates lookup to the isolated child class loader.
	 *
	 * @param name class name
	 * @return class from primary shadow or isolated JARs
	 * @throws ClassNotFoundException if the child loader cannot resolve the name
	 */
	private Class<?> loadIsolatedClass(String name) throws ClassNotFoundException {
		if (kernelAuthLoader instanceof KernelAuthOnlyClassLoader authLoader) {
			return authLoader.loadFromIsolatedJars(name);
		}
		throw new ClassNotFoundException(name);
	}

	/**
	 * Loads a class from primary classpath URLs only (never from the kernel-auth JAR).
	 * <p>
	 * Used by {@link KernelAuthOnlyClassLoader} so service-module shadow classes
	 * ({@code ValidateTokenHelper}, {@code SelfTokenRestInterceptor}, …) share one {@code Class}
	 * definition with Spring {@code @Bean} registration and avoid duplicate-type ambiguity.
	 * </p>
	 *
	 * @param name binary class name
	 * @return class from primary URLs
	 * @throws ClassNotFoundException if not present on the primary classpath
	 */
	Class<?> loadPrimaryClassOnly(String name) throws ClassNotFoundException {
		Class<?> loaded = findLoadedClass(name);
		if (loaded != null) {
			return loaded;
		}
		return findClass(name);
	}

	/** @return {@code true} for {@code io.mosip.kernel.auth.*} */
	private static boolean isKernelAuthPackage(String name) {
		return name.startsWith("io.mosip.kernel.auth.");
	}

	/**
	 * Packages that kernel-auth shades and must never load from its JAR.
	 *
	 * @return {@code true} for Spring, Jackson, AspectJ, Logback, Log4j prefixes
	 */
	private static boolean isKernelAuthShadedPackage(String name) {
		return name.startsWith("org.springframework.") || name.startsWith("com.fasterxml.jackson.")
				|| name.startsWith("org.aspectj.") || name.startsWith("ch.qos.logback.")
				|| name.startsWith("org.apache.logging.log4j.");
	}

	/**
	 * JDK/platform types delegated to the parent loader.
	 * <p>
	 * JAXB/JAX-WS implementation classes are excluded — they are not in the JDK since Java 11.
	 * </p>
	 *
	 * @param name binary class name
	 * @return {@code true} if the name should load from the platform parent
	 */
	private static boolean isPlatformClass(String name) {
		if (isJaxbImplementationClass(name)) {
			return false;
		}
		return name.startsWith("java.") || name.startsWith("javax.sql.") || isJdkJavaxXmlClass(name)
				|| name.startsWith("javax.crypto.") || name.startsWith("javax.net.")
				|| name.startsWith("javax.security.") || name.startsWith("javax.naming.")
				|| name.startsWith("javax.management.")
				|| name.startsWith("sun.") || name.startsWith("com.sun.") || name.startsWith("jdk.")
				|| name.startsWith("org.xml.") || name.startsWith("org.w3c.");
	}

	/** JAXB 2.x runtime (CBEFF/BIR) — not part of the JDK since Java 11; must load from app classpath. */
	private static boolean isJaxbImplementationClass(String name) {
		return name.startsWith("com.sun.xml.bind.") || name.startsWith("com.sun.istack.")
				|| name.startsWith("org.glassfish.jaxb.");
	}

	/**
	 * JDK-bundled {@code javax.xml.*} API types (excludes JAXB/JAX-WS implementation packages).
	 *
	 * @param name binary class name
	 * @return {@code true} for JDK XML API classes
	 */
	private static boolean isJdkJavaxXmlClass(String name) {
		if (!name.startsWith("javax.xml.")) {
			return false;
		}
		return !name.startsWith("javax.xml.bind.") && !name.startsWith("javax.xml.ws.");
	}

	/**
	 * Resolves a single resource from primary URLs, then kernel-auth (unless excluded), then parent.
	 *
	 * @param name resource path (for example {@code META-INF/spring.factories})
	 * @return resource URL or {@code null}
	 */
	@Override
	public URL getResource(String name) {
		if (!isFilteredMetadataName(name)) {
			URL resource = findResourceOnPrimaryOrKernelAuth(name);
			return resource != null ? resource : getParent().getResource(name);
		}
		try {
			Enumeration<URL> resources = getResources(name);
			return resources.hasMoreElements() ? resources.nextElement() : null;
		}
		catch (IOException ex) {
			return null;
		}
	}

	/**
	 * Looks up a resource on primary classpath first, then kernel-auth child loader.
	 *
	 * @param name resource path
	 * @return URL or {@code null}
	 */
	private URL findResourceOnPrimaryOrKernelAuth(String name) {
		URL resource = findResource(name);
		if (resource != null) {
			return resource;
		}
		if (isKernelAuthExcludedResourceName(name)) {
			return null;
		}
		return kernelAuthLoader.getResource(name);
	}

	/**
	 * Aggregates resources from primary and kernel-auth loaders; applies metadata filtering for Spring factories.
	 * <p>
	 * Results are cached when {@code idrepo.classloader.resources.cache} is not {@code false}
	 * (default on). Cache keys are resource names; values are immutable URL lists. Each call still
	 * returns a fresh {@link Enumeration} over the cached list.
	 * </p>
	 *
	 * @param name resource path
	 * @return enumeration of matching URLs (may be empty)
	 * @throws IOException if enumeration fails
	 */
	@Override
	public Enumeration<URL> getResources(String name) throws IOException {
		if (!isResourcesCacheEnabled()) {
			return Collections.enumeration(resolveResources(name));
		}
		List<URL> cached = resourcesCache.get(name);
		if (cached != null) {
			return Collections.enumeration(cached);
		}
		List<URL> resolved = List.copyOf(resolveResources(name));
		List<URL> winner = resourcesCache.putIfAbsent(name, resolved);
		return Collections.enumeration(winner != null ? winner : resolved);
	}

	/** @return {@code true} unless {@code -Didrepo.classloader.resources.cache=false} */
	private static boolean isResourcesCacheEnabled() {
		return !"false".equalsIgnoreCase(System.getProperty(RESOURCES_CACHE_PROPERTY, "true"));
	}

	/**
	 * Uncached resource aggregation used by {@link #getResources(String)}.
	 *
	 * @param name resource path
	 * @return mutable list of matching URLs (may be empty)
	 * @throws IOException if enumeration fails
	 */
	private List<URL> resolveResources(String name) throws IOException {
		if (!isFilteredMetadataName(name)) {
			List<URL> urls = new ArrayList<>();
			Enumeration<URL> primary = findResources(name);
			while (primary.hasMoreElements()) {
				urls.add(primary.nextElement());
			}
			if (!isKernelAuthExcludedResourceName(name)) {
				Enumeration<URL> kernelAuth = kernelAuthLoader.getResources(name);
				while (kernelAuth.hasMoreElements()) {
					URL url = kernelAuth.nextElement();
					if (!urls.contains(url)) {
						urls.add(url);
					}
				}
			}
			return urls;
		}
		List<URL> filtered = new ArrayList<>();
		Enumeration<URL> resources = findResources(name);
		while (resources.hasMoreElements()) {
			URL url = resources.nextElement();
			if (!shouldFilterMetadataResource(name, url)) {
				filtered.add(url);
			}
		}
		return filtered;
	}

	/** @return {@code true} for Spring Boot auto-configuration metadata paths */
	private static boolean isFilteredMetadataName(String name) {
		return SPRING_FACTORIES.equals(name) || name.startsWith(SPRING_METADATA_PREFIX);
	}

	/** @return {@code true} for {@code META-INF/services/*} (kernel-auth SPI must not register) */
	private static boolean isKernelAuthExcludedResourceName(String name) {
		return name.startsWith("META-INF/services/");
	}

	/**
	 * Decides whether a metadata URL should be omitted from {@link #getResources(String)}.
	 * <p>
	 * Drops kernel-auth Spring metadata and duplicate springdoc {@code spring.factories}.
	 * </p>
	 *
	 * @param name resource path
	 * @param url  candidate URL
	 * @return {@code true} to exclude this URL from the result
	 */
	private static boolean shouldFilterMetadataResource(String name, URL url) {
		String location = url.toExternalForm().toLowerCase();
		if (location.contains(KERNEL_AUTH_ADAPTER) || location.contains("biosdk-client-jar-with-dependencies")) {
			return isFilteredMetadataName(name);
		}
		return SPRING_FACTORIES.equals(name) && location.contains("springdoc-openapi");
	}

	/**
	 * Detects the isolated fat JARs on the process classpath string.
	 *
	 * @param entry single {@code java.class.path} entry (file path)
	 * @return {@code true} if the path contains an isolated JAR keyword
	 */
	private static boolean isIsolatedClasspathEntry(String entry) {
		String path = entry.replace('\\', '/').toLowerCase();
		return path.contains(KERNEL_AUTH_ADAPTER) || path.contains("biosdk-client-jar-with-dependencies");
	}

	/**
	 * Child {@link URLClassLoader} scoped to the isolated JARs only.
	 * <p>
	 * Shaded Spring/Jackson/Logback requests delegate to the parent filtering loader so
	 * {@code AuthFilter} bytecode links against application Spring 7 types.
	 * </p>
	 */
	private static final class KernelAuthOnlyClassLoader extends URLClassLoader {

		static {
			ClassLoader.registerAsParallelCapable();
		}

		/**
		 * @param isolatedJarUrls URLs of the isolated JARs
		 * @param parent           parent filtering class loader
		 */
		private KernelAuthOnlyClassLoader(URL[] isolatedJarUrls, ClassLoader parent) {
			super(isolatedJarUrls, parent);
		}

		/** Restricts resource lookup to these JARs (no parent delegation for resources). */
		@Override
		public URL getResource(String name) {
			return findResource(name);
		}

		/** Restricts resource enumeration to these JARs. */
		@Override
		public Enumeration<URL> getResources(String name) throws IOException {
			return findResources(name);
		}

		/**
		 * Loads shaded packages from parent; auth/isolated packages from primary shadow or these JARs.
		 *
		 * @param name    binary class name
		 * @param resolve whether to resolve
		 * @return loaded class
		 * @throws ClassNotFoundException if resolution fails
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (isPlatformClass(name) || isKernelAuthShadedPackage(name)) {
				return getParent().loadClass(name);
			}
			try {
				Class<?> clazz = loadFromIsolatedJars(name);
				if (resolve) {
					resolveClass(clazz);
				}
				return clazz;
			}
			catch (ClassNotFoundException ex) {
				return getParent().loadClass(name);
			}
		}

		/**
		 * Resolves isolated classes: primary classpath shadow first, then isolated JARs.
		 *
		 * @param name binary class name
		 * @return loaded class
		 * @throws ClassNotFoundException if neither primary nor JARs contain the class
		 */
		private Class<?> loadFromIsolatedJars(String name) throws ClassNotFoundException {
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded != null) {
					return loaded;
				}
				ClassLoader parent = getParent();
				if (parent instanceof KernelAuthSpringFactoriesFilteringClassLoader filtering) {
					try {
						return filtering.loadPrimaryClassOnly(name);
					}
					catch (ClassNotFoundException ignored) {
						// fall through to isolated jars
					}
				}
				Class<?> clazz = findClass(name);
				resolveClass(clazz);
				return clazz;
			}
		}

	}
}