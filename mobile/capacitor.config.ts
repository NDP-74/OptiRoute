import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.optiroute.mobile',
  appName: 'OptiRoute',
  webDir: 'dist',
  android: {
    allowMixedContent: true,
  }
};

export default config;
