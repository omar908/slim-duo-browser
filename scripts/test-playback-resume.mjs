import fs from 'node:fs';
import vm from 'node:vm';
const source=fs.readFileSync('app/src/main/assets/playback_resume.js','utf8');
const cases=fs.readFileSync('app/src/androidTest/assets/resume_recovery_cases.js','utf8');
const run=vm.runInNewContext(cases,{URL});
for(const name of run(source)) console.log('PASS '+name);
