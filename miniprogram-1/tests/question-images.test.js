const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

function component() {
  let definition, preview;
  vm.runInNewContext(fs.readFileSync(require.resolve('../components/question-images/question-images.js'), 'utf8'), {
    Component: value => { definition = value; },
    wx: { previewImage: args => { preview = args; }, showToast() {} }, Date
  });
  definition.setData = values => {
    for (const [key, value] of Object.entries(values)) {
      const match = /^items\[(\d+)\]\.(\w+)$/.exec(key);
      if (match) definition.data.items[Number(match[1])][match[2]] = value;
      else definition.data[key] = value;
    }
  };
  return { definition, preview: () => preview };
}

test('preview starts from selected image and only contains the current group', () => {
  const { definition, preview } = component();
  definition.observers['images,groupKey'].call(definition, [
    { assetId: 'a', url: 'https://oss.test/a.png' },
    { assetId: 'b', url: 'https://oss.test/b.png' },
    { assetId: 'bad', url: 'javascript:alert(1)' }
  ], '1-question');
  definition.methods.preview.call(definition, { currentTarget: { dataset: { index: 1 } } });
  assert.equal(preview().current, 'https://oss.test/b.png');
  assert.deepEqual(Array.from(preview().urls), ['https://oss.test/a.png', 'https://oss.test/b.png']);
});

test('image failure retries alone and changing question clears old error state', () => {
  const { definition } = component();
  definition.observers['images,groupKey'].call(definition, [{ assetId: 'a', url: 'https://oss.test/a.png' }], '1-question');
  definition.methods.failed.call(definition, { currentTarget: { dataset: { index: 0 } } });
  assert.equal(definition.data.items[0].failed, true);
  definition.methods.retry.call(definition, { currentTarget: { dataset: { index: 0 } } });
  assert.equal(definition.data.items[0].failed, false);
  assert.match(definition.data.items[0].displayUrl, /retry=/);
  definition.observers['images,groupKey'].call(definition, [{ assetId: 'b', url: 'https://oss.test/b.png' }], '2-question');
  assert.equal(definition.data.items[0].failed, false);
  assert.equal(definition.data.items[0].displayUrl, 'https://oss.test/b.png');
});
