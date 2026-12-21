package io.agentguard.cli;

/** Process exit codes shared by every command (also documented in README). */
public final class ExitCodes {

  /** Nothing to report. */
  public static final int OK = 0;

  /** Policy violation, e.g. drift against the lockfile. */
  public static final int VIOLATION = 1;

  /** Bad arguments or unreadable input files. */
  public static final int USAGE = 2;

  /** A server could not be scanned. */
  public static final int SCAN_ERROR = 3;

  private ExitCodes() {}
}
