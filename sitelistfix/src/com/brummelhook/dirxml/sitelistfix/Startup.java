package com.brummelhook.dirxml.sitelistfix;

import org.eclipse.ui.IStartup;

/**
 * Runs the fix once after the workbench has started. Loading this class also
 * activates the bundle, so {@link Activator#stop} runs the fix again at shutdown.
 */
public class Startup implements IStartup {

	@Override
	public void earlyStartup() {
		SiteListFix.run("startup");
	}
}
