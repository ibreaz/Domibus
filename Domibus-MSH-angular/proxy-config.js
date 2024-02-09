const PROXY_CONFIG = {
  "/domibus/rest/**": {
    target: "http://localhost:8850",
    changeOrigin: true,
    secure: false,
    logLevel: "debug",
  }
};

module.exports = PROXY_CONFIG;
