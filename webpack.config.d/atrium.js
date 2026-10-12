// Atrium webpack additions (merged into the Kotlin Gradle plugin's generated config).
// - publicPath "/": deep links (/c/<id>) must load chunks and assets from the root.
// - fonts referenced from CSS (JetBrains Mono, KaTeX) are emitted as files under /assets/.
// - the dev server (jsBrowserDevelopmentRun) proxies the API and socket.io to a running backend:
//   ATRIUM_PROXY (default http://127.0.0.1:21200), and listens on ATRIUM_DEV_PORT (default: proxy port + 2).
config.output = config.output || {};
config.output.publicPath = "/";
config.output.chunkFilename = "chunks/[name]-[contenthash:8].js";
config.module.rules.push({
  test: /\.(woff2?|ttf|eot|otf)$/i,
  type: "asset/resource",
  generator: { filename: "assets/[name]-[contenthash:8][ext]" },
});
config.performance = { hints: false };
if (config.devServer) {
  const target = process.env.ATRIUM_PROXY || "http://127.0.0.1:21200";
  config.devServer.host = "127.0.0.1";
  config.devServer.port = Number(process.env.ATRIUM_DEV_PORT || Number(new URL(target).port) + 2);
  config.devServer.historyApiFallback = true;
  config.devServer.proxy = [
    { context: ["/api", "/ws", "/oauth", "/health", "/ollama", "/openai"], target, ws: true, changeOrigin: true },
  ];
}
