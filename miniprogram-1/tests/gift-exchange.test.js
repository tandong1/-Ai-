const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
function setup(post, get = () => Promise.resolve([])) {
  let page; const stored=[]; const app={globalData:{}};
  vm.runInNewContext(fs.readFileSync(require.resolve('../pages/shop/shop.js'),'utf8'),{
    Page: p=>page=p, getApp:()=>app,
    require:()=>({post,get}),
    wx:{setStorageSync:(...args)=>stored.push(args),showToast(){},showLoading(){},hideLoading(){}},console
  });
  page.setData=values=>Object.assign(page.data,values);
  page.data.currentUser={id:1,totalPoints:100}; page.data.totalPoints=100;
  page.data.selectedGift={id:2,points:30,giftType:'physical'};
  page.data.exchangeRequestId='same-request';
  page.data.exchangeForm={recipient:'姓名',phone:'13800000000',address:'地址'};
  return {page,stored,app};
}
const tick=()=>new Promise(resolve=>setImmediate(resolve));
test('exchange waits for server and persists the authoritative balance',async()=>{
  let resolve, payload;
  const {page,stored,app}=setup((url,data)=>{assert.equal(url,'/gifts/exchange');payload=data;return new Promise(r=>resolve=r);});
  page.exchangeGift();assert.equal(page.data.totalPoints,100);assert.equal(stored.length,0);
  resolve({totalPoints:65});await tick();
  assert.equal(payload.requestId,'same-request');assert.equal(page.data.totalPoints,65);
  assert.equal(app.globalData.currentUser.totalPoints,65);assert.equal(stored[0][1].totalPoints,65);
  assert.equal(page.data.selectedGift,null);assert.equal(Object.keys(page.data.exchangeForm).length,0);
});
test('failure preserves balance and request ID for retry without local awards',async()=>{
  let calls=0;
  const {page,stored}=setup(()=>{calls++;return Promise.reject(new Error('network'));});
  page.exchangeGift();page.exchangeGift();await tick();
  assert.equal(calls,1);assert.equal(stored.length,0);assert.equal(page.data.totalPoints,100);
  assert.equal(page.data.exchangeRequestId,'same-request');assert.equal(page.data.submitting,false);
});
test('physical address and virtual account details are required before submitting',()=>{
  let calls=0;const {page}=setup(()=>{calls++;return Promise.resolve({});});
  page.data.exchangeForm.address='';page.exchangeGift();assert.equal(calls,0);
  page.data.selectedGift.giftType='virtual';page.data.exchangeForm={account:'a'};page.exchangeGift();assert.equal(calls,0);
});
test('SKU exchange submits the selected specification and server price version', async()=>{
  let payload;const {page}=setup((url,data)=>{payload=data;return Promise.resolve({totalPoints:55});});
  page.data.selectedGift.hasSkus=true;
  page.data.detail={available:true,skus:[{id:10,name:'蓝色',points:45,stock:1,version:3}]};
  page.selectSku({currentTarget:{dataset:{id:10}}});
  page.exchangeGift();await tick();
  assert.equal(payload.skuId,10);assert.equal(payload.expectedPoints,45);assert.equal(payload.priceVersion,3);
});
test('SKU exchange is blocked until a valid specification is selected',()=>{
  let calls=0;const {page}=setup(()=>{calls++;return Promise.resolve({});});
  page.data.selectedGift.hasSkus=true;
  page.data.detail={available:true,skus:[{id:10,points:30,stock:0,version:1}]};
  page.selectSku({currentTarget:{dataset:{id:10}}});
  page.exchangeGift();assert.equal(calls,0);
});
test('insufficient points do not prevent browsing a gift',()=>{
  const {page}=setup(()=>Promise.resolve({}));
  page.data.totalPoints=0;page.data.selectedGift=null;
  page.data.gifts=[{id:3,points:30,stock:2,giftType:'physical'}];
  page.viewGiftDetail({currentTarget:{dataset:{id:3}}});
  assert.equal(page.data.selectedGift.id,3);
});
test('failed SKU detail load can be retried without losing the selected gift',async()=>{
  let calls=0;
  const {page}=setup(()=>Promise.resolve({}),()=>{
    calls++;
    return calls===1?Promise.reject(new Error('network')):Promise.resolve({available:true,skus:[]});
  });
  page.data.gifts=[{id:3,points:30,stock:2,giftType:'physical',hasSkus:true}];
  page.viewGiftDetail({currentTarget:{dataset:{id:3}}});
  await tick();
  assert.equal(page.data.selectedGift.id,3);
  assert.equal(page.data.detailError,'规格加载失败，请重试');
  assert.equal(page.data.detailLoading,false);
  page.loadGiftDetail();
  await tick();
  assert.equal(calls,2);
  assert.equal(page.data.detail.available,true);
  assert.equal(page.data.detailError,'');
});
