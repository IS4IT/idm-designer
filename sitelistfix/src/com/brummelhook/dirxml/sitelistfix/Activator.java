package com.brummelhook.dirxml.sitelistfix;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;

/**
 * Runs the fix at shutdown, so changes made during the session (package
 * installations) don't slow down the next start. This bundle stops before the
 * update configurator (higher start level), which then saves the cleaned
 * configuration.
 */
public class Activator implements BundleActivator {

	@Override
	public void start(BundleContext context) {
		// nothing to do; the fix runs from Startup and stop()
	}

	@Override
	public void stop(BundleContext context) {
		SiteListFix.run("shutdown");
	}
}
