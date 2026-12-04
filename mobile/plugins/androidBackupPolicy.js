const fs = require("node:fs/promises");
const path = require("node:path");
const { AndroidConfig, withAndroidManifest, withDangerousMod } = require("expo/config-plugins");

const domains = [
  "root", "file", "database", "sharedpref", "external",
  "device_root", "device_file", "device_database", "device_sharedpref",
];

function excludeAll(indent) {
  return domains.map((domain) => `${indent}<exclude domain="${domain}" path="."/>`).join("\n");
}

module.exports = function androidBackupPolicy(config) {
  config = withAndroidManifest(config, (mod) => {
    const application = AndroidConfig.Manifest.getMainApplicationOrThrow(mod.modResults);
    application.$["android:allowBackup"] = "false";
    application.$["android:fullBackupContent"] = "@xml/scs360_backup_rules";
    application.$["android:dataExtractionRules"] = "@xml/scs360_data_extraction_rules";
    return mod;
  });

  return withDangerousMod(config, ["android", async (mod) => {
    const xml = path.join(mod.modRequest.platformProjectRoot, "app", "src", "main", "res", "xml");
    const declaration = '<?xml version="1.0" encoding="utf-8"?>\n';
    await fs.mkdir(xml, { recursive: true });
    await fs.writeFile(path.join(xml, "scs360_backup_rules.xml"),
      `${declaration}<full-backup-content>\n${excludeAll("    ")}\n</full-backup-content>\n`);
    await fs.writeFile(path.join(xml, "scs360_data_extraction_rules.xml"),
      `${declaration}<data-extraction-rules>\n    <cloud-backup>\n${excludeAll("        ")}\n    </cloud-backup>\n    <device-transfer>\n${excludeAll("        ")}\n    </device-transfer>\n</data-extraction-rules>\n`);
    return mod;
  }]);
};
