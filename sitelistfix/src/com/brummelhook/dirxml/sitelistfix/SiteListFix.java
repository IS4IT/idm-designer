package com.brummelhook.dirxml.sitelistfix;

import java.net.URL;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.update.configurator.ConfiguratorUtils;
import org.eclipse.update.configurator.IPlatformConfiguration;
import org.eclipse.update.configurator.IPlatformConfiguration.ISiteEntry;
import org.eclipse.update.configurator.IPlatformConfiguration.ISitePolicy;
import org.osgi.framework.Bundle;

/**
 * Removes the exclusion list from the packages site (packages/eclipse/) in the
 * update configurator's platform configuration and saves it.
 *
 * Designer patches and package installations can leave this list filled with
 * many plugin paths (USER-EXCLUDE policy, "list" attribute in
 * configuration/org.eclipse.update/platform.xml). Designer works with it, but
 * starts much slower. Designer loads the packages itself, so the list is not
 * needed. The site with the Designer core (platform:/base/) is never changed:
 * its list excludes plugins superseded by patches.
 *
 * The change goes through the configurator's in-memory configuration, because
 * the configurator writes that state back to platform.xml at shutdown.
 */
final class SiteListFix {

	static final String BUNDLE_ID = "com.brummelhook.dirxml.sitelistfix";
	static final String DISABLE_PROPERTY = BUNDLE_ID + ".disabled";

	private SiteListFix() {
	}

	/** @param when "startup" or "shutdown", only used in the log message */
	static synchronized void run(String when) {
		if (Boolean.getBoolean(DISABLE_PROPERTY)) {
			return;
		}
		try {
			IPlatformConfiguration config = ConfiguratorUtils.getCurrentPlatformConfiguration();
			if (config == null) {
				return;
			}
			boolean changed = false;
			for (ISiteEntry site : config.getConfiguredSites()) {
				if (!isPackagesSite(site.getURL())) {
					continue;
				}
				ISitePolicy policy = site.getSitePolicy();
				if (policy == null || policy.getType() != ISitePolicy.USER_EXCLUDE) {
					continue;
				}
				String[] list = policy.getList();
				if (list == null || list.length == 0) {
					continue;
				}
				site.setSitePolicy(config.createSitePolicy(ISitePolicy.USER_EXCLUDE, new String[0]));
				changed = true;
				log(IStatus.INFO, "Removed " + list.length + " entries from the exclusion list of site "
						+ site.getURL() + " (" + when + "), first: " + list[0], null);
			}
			if (changed) {
				config.save();
			}
		} catch (Throwable t) {
			log(IStatus.WARNING, "Could not clean the exclusion list of the packages site (" + when + ")", t);
		}
	}

	static boolean isPackagesSite(URL url) {
		if (url == null) {
			return false;
		}
		String s = url.toExternalForm().replace('\\', '/');
		if (!s.endsWith("/")) {
			s += "/";
		}
		return s.endsWith("/packages/eclipse/") || s.equals("file:packages/eclipse/");
	}

	private static void log(int severity, String message, Throwable t) {
		try {
			Bundle bundle = Platform.getBundle(BUNDLE_ID);
			if (bundle == null) {
				return;
			}
			ILog log = Platform.getLog(bundle);
			log.log(new Status(severity, BUNDLE_ID, message, t));
		} catch (Throwable ignored) {
			// logging must never break startup or shutdown
		}
	}
}
