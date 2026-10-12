// Unit tests run in the system Chrome, headless. CHROME_BIN can override the binary.
process.env.CHROME_BIN = process.env.CHROME_BIN || "/usr/bin/google-chrome";
config.set({
  browsers: ["AtriumChromeHeadless"],
  customLaunchers: {
    AtriumChromeHeadless: { base: "ChromeHeadless", flags: ["--no-sandbox", "--disable-gpu"] },
  },
  client: { mocha: { timeout: 10000 } },
});
