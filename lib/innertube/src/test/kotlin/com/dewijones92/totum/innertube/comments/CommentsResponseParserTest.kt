package com.dewijones92.totum.innertube.comments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentsResponseParserTest {

    private fun res(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/$name")) { "fixture $name missing" }
            .bufferedReader().readText()

    @Test
    fun `finds the comment section continuation token`() {
        assertEquals(
            "COMMENT_TOKEN_123456789012",
            CommentsResponseParser.findCommentsContinuation(res("comments_section_sample.json")),
        )
    }

    @Test
    fun `no comment section means no token`() {
        assertNull(CommentsResponseParser.findCommentsContinuation("""{"contents":{}}"""))
    }

    @Test
    fun `parses top-level comments and drops replies`() {
        val comments = (
            CommentsResponseParser.parseComments(res("comments_page_sample.json"))
                as CommentsResult.Success
            ).comments

        assertEquals(listOf("c1", "c2"), comments.map { it.id })
    }

    @Test
    fun `maps text, author, avatar, time, counts and badges`() {
        val first = (
            CommentsResponseParser.parseComments(res("comments_page_sample.json"))
                as CommentsResult.Success
            ).comments.first()

        assertEquals("Alice", first.author)
        assertEquals("First comment", first.text)
        assertEquals("2 days ago", first.publishedTime)
        assertEquals("393", first.likeCount)
        assertEquals(21, first.replyCount)
        assertEquals("21", first.replyCountText)
        assertTrue(first.isVerified)
        assertFalse(first.isCreator)
        assertFalse(first.isPinned)
        assertFalse(first.isHearted)
        assertFalse(first.isEdited)
        assertEquals("https://yt3.example/Alice.jpg", first.authorAvatarUrl?.value)
    }

    @Test
    fun `creator badge is read`() {
        val creator = (
            CommentsResponseParser.parseComments(res("comments_page_sample.json"))
                as CommentsResult.Success
            ).comments.first { it.id == "c2" }
        assertTrue(creator.isCreator)
    }

    @Test
    fun `a response with no comment entities is empty, not an error`() {
        val result = CommentsResponseParser.parseComments("""{"frameworkUpdates":{}}""")
        assertEquals(emptyList<Comment>(), (result as CommentsResult.Success).comments)
    }

    @Test
    fun `unparseable json is a failure`() {
        assertTrue(CommentsResponseParser.parseComments("nope") is CommentsResult.Failure)
    }

    @Test
    fun `parses pinned, hearted, edited, formatted counts, sort tokens and next page token`() {
        val result = CommentsResponseParser.parseComments(RICH_COMMENTS_JSON) as CommentsResult.Success
        assertEquals("1,482", result.totalCountText)
        assertEquals(
            mapOf(CommentSort.TOP to "SORT_TOP", CommentSort.NEWEST to "SORT_NEWEST"),
            result.sortTokens,
        )
        assertEquals("NEXT_PAGE_TOKEN", result.continuation)
        assertEquals(listOf("c1", "c2"), result.comments.map { it.id })

        val pinned = result.comments[0]
        assertTrue(pinned.isPinned)
        assertTrue(pinned.isCreator)
        assertTrue(pinned.isVerified)
        assertFalse(pinned.isHearted)
        assertFalse(pinned.isEdited)
        assertEquals("2.4K", pinned.likeCount)
        assertEquals(1024, pinned.replyCount)
        assertEquals("1,024", pinned.replyCountText)
        assertEquals("REPLY_c1", pinned.replyToken)

        val hearted = result.comments[1]
        assertFalse(hearted.isPinned)
        assertTrue(hearted.isHearted)
        assertTrue(hearted.isEdited)
        assertEquals("4 hours ago", hearted.publishedTime)
        assertNull(hearted.likeCount)
        assertEquals(0, hearted.replyCount)
        assertEquals("1.2K", hearted.replyCountText)
    }

    @Test
    fun `supports localized sort menu fallback, simpleText count, and tooltip heart fallback`() {
        val body = """
            {
              "frameworkUpdates": {"entityBatchUpdate": {"mutations": [
                {"payload": {"commentEntityPayload": {
                  "properties": {
                    "commentId": "c1",
                    "content": {"content": "Lovely tune"},
                    "publishedTime": "3 days ago",
                    "isPinned": true,
                    "isEdited": true,
                    "replyLevel": 0
                  },
                  "author": {"displayName": "Maren Finch"},
                  "toolbar": {"heartActiveTooltip": "Hearted by Rowan Vale"}
                }}}
              ]}},
              "onResponseReceivedEndpoints": [
                {"reloadContinuationItemsCommand": {
                  "targetId": "comments-section-header",
                  "continuationItems": [{
                    "commentsHeaderRenderer": {
                      "countText": {"simpleText": "88 Comments"},
                      "sortMenu": {"sortFilterSubMenuRenderer": {"subMenuItems": [
                        {
                          "title": "Populaire",
                          "continuation": {"reloadContinuationData": {"continuation": "TOK_0"}}
                        },
                        {
                          "title": "Recent",
                          "continuation": {"reloadContinuationData": {"continuation": "TOK_1"}}
                        }
                      ]}}
                    }
                  }]
                }},
                {"appendContinuationItemsAction": {
                  "continuationItems": [
                    {"continuationItemRenderer": {
                      "button": {"buttonRenderer": {"command": {"continuationCommand": {"token": "APPEND_NEXT"}}}}
                    }}
                  ]
                }}
              ]
            }
        """.trimIndent()

        val result = CommentsResponseParser.parseComments(body) as CommentsResult.Success
        assertEquals("88", result.totalCountText)
        assertEquals(mapOf(CommentSort.TOP to "TOK_0", CommentSort.NEWEST to "TOK_1"), result.sortTokens)
        assertEquals("APPEND_NEXT", result.continuation)
        val comment = result.comments.single()
        assertTrue(comment.isPinned)
        assertTrue(comment.isHearted)
        assertTrue(comment.isEdited)
        assertEquals("3 days ago", comment.publishedTime)
    }

    @Test
    fun `a field that turned into an object is left out, never a crash`() {
        val body = """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"payload":{"commentEntityPayload":{
                "properties":{"commentId":"c1","content":{"content":"Hi"},"replyLevel":0,
                  "publishedTime":{"text":"1 day ago"},"pinnedText":["Pinned"]},
                "author":{"displayName":"Maren Finch","isCreator":{"value":true}}}}}
            ]}}}
        """.trimIndent()
        val comment = (CommentsResponseParser.parseComments(body) as CommentsResult.Success).comments.single()
        assertEquals("Hi", comment.text)
        assertNull(comment.publishedTime)
        assertFalse(comment.isPinned)
        assertFalse(comment.isCreator)
    }

    @Test
    fun `attaches a reply token to a comment from its commentThreadRenderer`() {
        val body = """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"payload":{"commentEntityPayload":{
                "properties":{"commentId":"c1","content":{"content":"Hi"},"replyLevel":0},
                "author":{"displayName":"Maren Finch"},"toolbar":{"replyCount":"2"}}}}
            ]}},
             "onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{
               "targetId":"comments-section","continuationItems":[
                 {"commentThreadRenderer":{
                   "commentViewModel":{"commentViewModel":{"commentId":"c1"}},
                   "replies":{"commentRepliesRenderer":{"contents":[
                     {"continuationItemRenderer":{
                       "continuationEndpoint":{"continuationCommand":{"token":"REPLYTOKEN_c1"}}
                     }}
                   ]}}}}
               ]}}]}
        """.trimIndent()
        val result = CommentsResponseParser.parseComments(body) as CommentsResult.Success
        assertEquals("REPLYTOKEN_c1", result.comments.single().replyToken)
        assertNull(result.continuation)
    }

    @Test
    fun `a comment with no replies renderer has no reply token`() {
        val body = """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"payload":{"commentEntityPayload":{
                "properties":{"commentId":"c1","content":{"content":"Hi"},"replyLevel":0},
                "author":{"displayName":"Maren Finch"}}}}
            ]}}}
        """.trimIndent()
        val comment = (CommentsResponseParser.parseComments(body) as CommentsResult.Success).comments.single()
        assertNull(comment.replyToken)
    }

    @Test
    fun `parses replies with badges and the show-more token`() {
        val body = """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"payload":{"commentEntityPayload":{
                "properties":{
                  "commentId":"c1.r1",
                  "content":{"content":"reply one"},
                  "publishedTime":"1 hour ago (edited)",
                  "replyLevel":1,
                  "toolbarStateKey":"rk1"
                },
                "author":{"displayName":"Rowan Vale","isCreator":true}}}},
              {"payload":{"engagementToolbarStateEntityPayload":{
                "key":"rk1","heartState":"TOOLBAR_HEART_STATE_HEARTED"}}}
            ]}},
             "onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
               {"continuationItemRenderer":{
                 "button":{"buttonRenderer":{"command":{"continuationCommand":{"token":"MORE_c1"}}}}
               }}
             ]}}]}
        """.trimIndent()
        val result = CommentsResponseParser.parseReplies(body) as RepliesResult.Success
        val reply = result.replies.single()
        assertEquals("c1.r1", reply.id)
        assertEquals("reply one", reply.text)
        assertEquals("1 hour ago", reply.publishedTime)
        assertTrue(reply.isCreator)
        assertTrue(reply.isHearted)
        assertTrue(reply.isEdited)
        assertEquals("MORE_c1", result.continuation)
    }

    @Test
    fun `replies with no further page have a null continuation`() {
        val body = """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"payload":{"commentEntityPayload":{
                "properties":{"commentId":"c1.r1","content":{"content":"only reply"},"replyLevel":1},
                "author":{"displayName":"Toby Alder"}}}}
            ]}},"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[]}}]}
        """.trimIndent()
        val result = CommentsResponseParser.parseReplies(body) as RepliesResult.Success
        assertEquals(1, result.replies.size)
        assertNull(result.continuation)
    }

    @Test
    fun `unparseable replies json is a failure`() {
        assertTrue(CommentsResponseParser.parseReplies("{bad") is RepliesResult.Failure)
    }

    private companion object {
        val RICH_COMMENTS_JSON = """
            {
              "frameworkUpdates": {"entityBatchUpdate": {"mutations": [
                {"payload": {"commentEntityPayload": {
                  "properties": {
                    "commentId": "c2",
                    "content": {"content": "Check 1:23 for the bridge sketch"},
                    "publishedTime": "4 hours ago (edited)",
                    "replyLevel": 0,
                    "toolbarStateKey": "key-c2"
                  },
                  "author": {"displayName": "Bramwell Oaks", "isCreator": false, "isVerified": false},
                  "toolbar": {"likeCountNotliked": "0", "replyCount": "1.2K"}
                }}},
                {"payload": {"commentEntityPayload": {
                  "properties": {
                    "commentId": "c1",
                    "content": {"content": "Welcome to the workshop notes"},
                    "publishedTime": "1 day ago",
                    "replyLevel": 0,
                    "toolbarStateKey": "key-c1"
                  },
                  "author": {"displayName": "Rowan Vale", "isCreator": true, "isVerified": true},
                  "toolbar": {"likeCountNotliked": "2.4K", "replyCount": "1,024"}
                }}},
                {"payload": {"engagementToolbarStateEntityPayload": {
                  "key": "key-c1",
                  "heartState": "TOOLBAR_HEART_STATE_UNHEARTED"
                }}},
                {"payload": {"engagementToolbarStateEntityPayload": {
                  "key": "key-c2",
                  "heartState": "TOOLBAR_HEART_STATE_HEARTED"
                }}}
              ]}},
              "onResponseReceivedEndpoints": [
                {"reloadContinuationItemsCommand": {
                  "targetId": "comments-section-header",
                  "continuationItems": [{
                    "commentsHeaderRenderer": {
                      "countText": {"runs": [{"text": "1,482"}, {"text": " Comments"}]},
                      "sortMenu": {"sortFilterSubMenuRenderer": {"subMenuItems": [
                        {
                          "title": "Top comments",
                          "serviceEndpoint": {"continuationCommand": {"token": "SORT_TOP"}}
                        },
                        {
                          "title": "Newest first",
                          "serviceEndpoint": {"continuationCommand": {"token": "SORT_NEWEST"}}
                        }
                      ]}}
                    }
                  }]
                }},
                {"reloadContinuationItemsCommand": {
                  "targetId": "comments-section",
                  "continuationItems": [
                    {"commentThreadRenderer": {
                      "commentViewModel": {"commentViewModel": {
                        "commentId": "c1",
                        "pinnedText": "Pinned by Rowan Vale"
                      }},
                      "replies": {"commentRepliesRenderer": {"contents": [
                        {"continuationItemRenderer": {
                          "continuationEndpoint": {"continuationCommand": {"token": "REPLY_c1"}}
                        }}
                      ]}}
                    }},
                    {"commentThreadRenderer": {
                      "commentViewModel": {"commentViewModel": {"commentId": "c2"}}
                    }},
                    {"continuationItemRenderer": {
                      "continuationEndpoint": {"continuationCommand": {"token": "NEXT_PAGE_TOKEN"}}
                    }}
                  ]
                }}
              ]
            }
        """.trimIndent()
    }
}
