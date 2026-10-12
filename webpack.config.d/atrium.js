// Atrium webpack additions (merged into the Kotlin Gradle plugin's generated config).
// - publicPath "/": deep links (/c/<id>) must load chunks and assets from the root.
// - fonts and images referenced from CSS (JetBrains Mono, KaTeX) are emitted as files.
// - the dev server proxies the API and socket.io to a backend (ATRIUM_BACKEND, default http://127.0.0.1:21200).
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
  const target = process.env.ATRIUM_BACKEND || "http://127.0.0.1:21200";
  config.devServer.historyApiFallback = true;
  config.devServer.proxy = [
    { context: ["/api", "/ws", "/oauth", "/health", "/ollama", "/openai"], target, ws: true, changeOrigin: true },
  ];
}
