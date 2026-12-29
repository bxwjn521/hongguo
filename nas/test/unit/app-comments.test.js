const { test } = require('node:test');
const assert = require('node:assert/strict');
const { parseComment, parseReply, parseCommentImages } = require('../../src/server/native/app-comments');

test('parseComment parses emoji text and comment image_data_list images', () => {
  const raw = {
    comment_id: '7718648791140582169',
    comment: {
      stat: { digg_count: 12, reply_count: 2 },
      common: {
        status: 1,
        create_timestamp: 1797143958,
        content: {
          text: '优势在我[笑哭][赞]',
          image_data_list: {
            image_data: [{
              web_url: 'https://p3-reading-sign.fqnovelpic.com/tos-cn-i-3jr8j4ixpe/abc~tplv-s85hriknmn-jpeg-v1:300:0.webp?lk3s=afabcc2b&x-expires=1800920277&x-signature=abc%3D',
              dynamic_url: 'https://p3-reading-sign.fqnovelpic.com/tos-cn-i-3jr8j4ixpe/abc~tplv-s85hriknmn-jpeg-v1:300:0.webp?lk3s=afabcc2b&x-expires=1800920277&x-signature=abc%3D',
              width: 360,
              height: 343,
            }],
          },
        },
        user_info: { user_id: '3916927365556404', base_info: { user_name: '细心温柔凌烈' } },
      },
    },
  };
  const item = parseComment(raw);
  assert.equal(item.content, '优势在我[笑哭][赞]');
  assert.equal(item.images.length, 1);
  assert.match(item.images[0].url, /^https:\/\/p3-reading-sign\.fqnovelpic\.com\//);
  assert.equal(item.images[0].width, 360);
  assert.equal(item.images[0].height, 343);
});

test('parseReply parses images and allows image-only comments', () => {
  const raw = {
    reply_id: '1234567890123456',
    reply: {
      stat: { digg_count: 3 },
      common: {
        status: 1,
        create_timestamp: 1797144000,
        content: {
          text: '',
          image_data_list: { image_data: [{ web_url: 'https://p3-novel.byteimg.com/comment-pic/test~tplv-shrink:300:0.webp', width: 100, height: 120 }] },
        },
        user_info: { user_id: '123456789', base_info: { user_name: '回复用户' } },
      },
    },
  };
  const reply = parseReply(raw);
  assert.equal(reply.content, '');
  assert.equal(reply.images.length, 1);
  assert.equal(reply.images[0].width, 100);
  assert.equal(parseComment({ comment: { common: { status: 1, content: { text: '', image_data_list: {} } } } }), null);
  assert.equal(parseCommentImages(null).length, 0);
});
