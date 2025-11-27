// RetrofitClient.kt

package com.hand.hand.api

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

// ===== 🎭 시연용 DEMO MODE =====
// ✅ true: Mock 데이터 사용 (시연용)
// ❌ false: 실제 API 호출 (운영용)
const val DEMO_MODE = true
// ==============================

object RetrofitClient {
    private const val BASE_URL = "https://gatewaytohand.store/api/"
    private var retrofitClient: Retrofit? = null

    @Volatile
    private var accessToken: String? = null

    // 로그인 성공 시 토큰 저장용
    fun setAccessToken(token: String?) {
        accessToken = token
    }

    fun isLoggedIn(): Boolean {
        return !accessToken.isNullOrBlank()
    }

    fun getClient(): Retrofit {
        if (retrofitClient == null) {
            // HTTP 로그 인터셉터
            val interceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
            }

            val client = OkHttpClient.Builder()
                .addInterceptor(MockInterceptor())  // 🎭 Mock 데이터 인터셉터 (제일 먼저)
                .addInterceptor { chain ->
                    val original = chain.request()
                    val builder = original.newBuilder()
                        .addHeader("Accept", "application/json")

                    // ★ 토큰이 있을 때 Authorization 헤더 추가
                    accessToken?.takeIf { it.isNotBlank() }?.let {
                        builder.addHeader("Authorization", "Bearer $it")
                        android.util.Log.d("RetrofitClient", "Attach Authorization: Bearer ${it.take(12)}...")
                    }

                    val req = builder.build()
                    android.util.Log.d("RetrofitClient", "→ ${req.method} ${req.url}")

                    // ★ proceed는 한 번만 호출해야 함
                    chain.proceed(req)
                }
                .addInterceptor(interceptor)
                .build()

            retrofitClient = Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
        }

        return retrofitClient!!
    }
}

// ===== 🎭 Mock Interceptor =====
class MockInterceptor : Interceptor {

    companion object {
        // Mock 질문 리스트
        private val mockQuestions = listOf(
            "오늘 무슨 일 있었어?",
            "헐.. 혹시 그 일 때문에 지금 많이 힘들어?",
            "그치만 그동안 넌 항상 잘해왔잖아. 이번에도 잘할 수 있을거야",
            "별 말씀을!"
        )

        private var questionIndex = 0  // 현재 질문 인덱스
        private const val MOCK_SESSION_ID = 99999L  // Mock 세션 ID

        // 🎯 오늘 다이어리 완료 여부 플래그
        @Volatile
        var isDiaryCompletedToday = false

        // Mock 초기화 (다이어리 시작 시)
        fun reset() {
            questionIndex = 0
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        if (!DEMO_MODE) {
            return chain.proceed(chain.request())  // DEMO_MODE false면 실제 API 호출
        }

        val request = chain.request()
        val url = request.url.toString()
        val method = request.method

        android.util.Log.d("MockInterceptor", "🎭 Mock: $method $url")

        // URL 패턴별로 Mock 응답 생성
        val mockResponseBody = when {
            url.contains("/diaries/today") -> mockTodayDiaryStatus()
            url.contains("/diaries/start") -> mockStartDiary()
            url.contains("/answer") && method == "POST" -> mockSendAnswer()
            url.contains("/complete") && method == "POST" -> mockCompleteDiary()
            url.contains("/diaries/my") && method == "GET" -> mockDiaryList(url)
            url.contains("/diaries/") && method == "GET" -> mockDiaryDetail()
            url.contains("/risk/today/exists") && method == "GET" -> mockRiskTodayExists()
            url.contains("/risk/today") && method == "GET" -> mockRiskToday()
            else -> null
        }

        return if (mockResponseBody != null) {
            Response.Builder()
                .code(200)
                .message("OK")
                .protocol(Protocol.HTTP_1_1)
                .request(request)
                .body(mockResponseBody.toResponseBody("application/json".toMediaTypeOrNull()))
                .build()
        } else {
            chain.proceed(request)  // Mock 없으면 실제 API 호출
        }
    }

    // 오늘의 다이어리 상태 Mock
    private fun mockTodayDiaryStatus(): String {
        return """
        {
            "success": true,
            "data": null,
            "message": null
        }
        """.trimIndent()
    }

    // 다이어리 시작 Mock
    private fun mockStartDiary(): String {
        reset()  // 질문 인덱스 초기화

        return """
        {
            "success": true,
            "data": {
                "sessionId": $MOCK_SESSION_ID,
                "questionNumber": 1,
                "questionText": "${mockQuestions[0]}"
            },
            "message": null
        }
        """.trimIndent()
    }

    // 답변 전송 Mock (다음 질문 반환)
    private fun mockSendAnswer(): String {
        questionIndex++

        return if (questionIndex < mockQuestions.size) {
            """
            {
                "success": true,
                "data": {
                    "sessionId": $MOCK_SESSION_ID,
                    "questionNumber": ${questionIndex + 1},
                    "questionText": "${mockQuestions[questionIndex]}",
                    "canFinish": ${questionIndex >= 2}
                },
                "message": null
            }
            """.trimIndent()
        } else {
            // 마지막 질문 이후엔 더 이상 질문 없음
            """
            {
                "success": true,
                "data": {
                    "sessionId": $MOCK_SESSION_ID,
                    "questionNumber": ${questionIndex + 1},
                    "questionText": "오늘 하루도 수고했어요!",
                    "canFinish": true
                },
                "message": null
            }
            """.trimIndent()
        }
    }

    // 다이어리 완료 Mock
    private fun mockCompleteDiary(): String {
        // 🎯 완료 플래그 설정
        isDiaryCompletedToday = true

        return """
        {
            "success": true,
            "data": {
                "sessionId": $MOCK_SESSION_ID,
                "emotions": {
                    "joy": 0.25,
                    "embarrassment": 0.10,
                    "anger": 0.15,
                    "anxiety": 0.20,
                    "hurt": 0.15,
                    "sadness": 0.15
                },
                "depressionScore": 32.0,
                "shortSummary": "오늘은 힘든 일이 있었지만, 잘 극복해냈어요.",
                "longSummary": "오늘 하루는 어려운 상황이 있었지만, 그동안 쌓아온 경험과 노력으로 잘 헤쳐나갔습니다. 힘든 순간에도 긍정적인 마음을 유지하려 노력한 모습이 인상적이었어요.",
                "emotionalAdvice": "힘든 시기를 잘 견뎌내고 있어요. 스스로를 격려하고 충분한 휴식을 취하는 것도 중요합니다.",
                "completedAt": "2025-11-19T15:30:00"
            },
            "message": null
        }
        """.trimIndent()
    }

    // 다이어리 목록 Mock (캘린더용 - 최근 7일)
    private fun mockDiaryList(url: String = ""): String {
        // 🎯 오늘 날짜 가져오기
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA)
            .format(java.util.Date())

        // 🎯 URL에서 오늘 날짜로 조회하는지 체크
        val isTodayQuery = url.contains("startDate=$today") && url.contains("endDate=$today")

        // 🎯 오늘만 조회하는 경우
        if (isTodayQuery) {
            return if (isDiaryCompletedToday) {
                """
                {
                    "success": true,
                    "data": {
                        "content": [
                            {
                                "sessionId": $MOCK_SESSION_ID,
                                "sessionDate": "$today",
                                "status": "COMPLETED",
                                "questionCount": 4,
                                "createdAt": "${today}T09:30:00",
                                "completedAt": "${today}T09:45:00",
                                "depressionScore": 32.0,
                                "shortSummary": "오늘 힘든 일을 극복해냈어요."
                            }
                        ],
                        "totalPages": 1,
                        "totalElements": 1
                    },
                    "message": null
                }
                """.trimIndent()
            } else {
                // 오늘 다이어리 없음 - 빈 배열 반환
                """
                {
                    "success": true,
                    "data": {
                        "content": [],
                        "totalPages": 0,
                        "totalElements": 0
                    },
                    "message": null
                }
                """.trimIndent()
            }
        }

        // 🎯 전체 목록 조회 (캘린더용)
        val todayDiaryJson = if (isDiaryCompletedToday) {
            """
                    {
                        "sessionId": $MOCK_SESSION_ID,
                        "sessionDate": "$today",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "${today}T09:30:00",
                        "completedAt": "${today}T09:45:00",
                        "depressionScore": 32.0,
                        "shortSummary": "오늘 힘든 일을 극복해냈어요."
                    },"""
        } else {
            "" // 오늘 데이터 없음
        }

        return """
        {
            "success": true,
            "data": {
                "content": [
                    $todayDiaryJson
                    {
                        "sessionId": 1000,
                        "sessionDate": "2025-11-19",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-17T09:30:00",
                        "completedAt": "2025-11-17T09:45:00",
                        "depressionScore": 32.0,
                        "shortSummary": "오늘 하루 힘들었어요."
                    },
                    {
                        "sessionId": 1001,
                        "sessionDate": "2025-11-18",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-17T09:30:00",
                        "completedAt": "2025-11-17T09:45:00",
                        "depressionScore": 72.0,
                        "shortSummary": "오늘 하루 나쁘지않았어요."
                    },
                    {
                        "sessionId": 1002,
                        "sessionDate": "2025-11-17",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-17T10:00:00",
                        "completedAt": "2025-11-17T10:15:00",
                        "depressionScore": 68.0,
                        "shortSummary": "평온한 하루를 보냈어요."
                    },
                    {
                        "sessionId": 1003,
                        "sessionDate": "2025-11-16",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-16T14:20:00",
                        "completedAt": "2025-11-16T14:35:00",
                        "depressionScore": 35.0,
                        "shortSummary": "조금 우울한 기분이 들었어요."
                    },
                    {
                        "sessionId": 1004,
                        "sessionDate": "2025-11-15",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-15T11:00:00",
                        "completedAt": "2025-11-15T11:15:00",
                        "depressionScore": 90.0,
                        "shortSummary": "기분 좋은 일이 많았어요!"
                    },
                    {
                        "sessionId": 1005,
                        "sessionDate": "2025-11-14",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-14T15:30:00",
                        "completedAt": "2025-11-14T15:45:00",
                        "depressionScore": 65.0,
                        "shortSummary": "평범한 하루였어요."
                    },
                    {
                        "sessionId": 1006,
                        "sessionDate": "2025-11-13",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-13T16:00:00",
                        "completedAt": "2025-11-13T16:15:00",
                        "depressionScore": 48.0,
                        "shortSummary": "약간 피곤한 하루였어요."
                    },
                    {
                        "sessionId": 1007,
                        "sessionDate": "2025-11-12",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-12T13:00:00",
                        "completedAt": "2025-11-12T13:15:00",
                        "depressionScore": 65.0,
                        "shortSummary": "활기찬 하루"
                    },
                    {
                        "sessionId": 1008,
                        "sessionDate": "2025-11-11",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-11T10:00:00",
                        "completedAt": "2025-11-11T10:15:00",
                        "depressionScore": 88.0,
                        "shortSummary": "정말 행복한 하루"
                    },
                    {
                        "sessionId": 1009,
                        "sessionDate": "2025-11-10",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-10T14:30:00",
                        "completedAt": "2025-11-10T14:45:00",
                        "depressionScore": 42.0,
                        "shortSummary": "조금 힘든 하루"
                    },
                    {
                        "sessionId": 1010,
                        "sessionDate": "2025-11-09",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-09T09:00:00",
                        "completedAt": "2025-11-09T09:15:00",
                        "depressionScore": 75.0,
                        "shortSummary": "좋은 하루"
                    },
                    {
                        "sessionId": 1011,
                        "sessionDate": "2025-11-08",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-08T16:00:00",
                        "completedAt": "2025-11-08T16:15:00",
                        "depressionScore": 58.0,
                        "shortSummary": "그럭저럭 괜찮은 하루"
                    },
                    {
                        "sessionId": 1012,
                        "sessionDate": "2025-11-07",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-07T11:30:00",
                        "completedAt": "2025-11-07T11:45:00",
                        "depressionScore": 92.0,
                        "shortSummary": "최고의 하루!"
                    },
                    {
                        "sessionId": 1013,
                        "sessionDate": "2025-11-06",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-06T13:00:00",
                        "completedAt": "2025-11-06T13:15:00",
                        "depressionScore": 38.0,
                        "shortSummary": "우울한 기분"
                    },
                    {
                        "sessionId": 1014,
                        "sessionDate": "2025-11-05",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-05T15:00:00",
                        "completedAt": "2025-11-05T15:15:00",
                        "depressionScore": 67.0,
                        "shortSummary": "평범한 하루"
                    },
                    {
                        "sessionId": 1015,
                        "sessionDate": "2025-11-04",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-04T10:30:00",
                        "completedAt": "2025-11-04T10:45:00",
                        "depressionScore": 81.0,
                        "shortSummary": "기분 좋은 하루"
                    },
                    {
                        "sessionId": 1016,
                        "sessionDate": "2025-11-03",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-03T14:00:00",
                        "completedAt": "2025-11-03T14:15:00",
                        "depressionScore": 52.0,
                        "shortSummary": "살짝 피곤한 하루"
                    },
                    {
                        "sessionId": 1017,
                        "sessionDate": "2025-11-02",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-02T09:30:00",
                        "completedAt": "2025-11-02T09:45:00",
                        "depressionScore": 78.0,
                        "shortSummary": "상쾌한 하루"
                    },
                    {
                        "sessionId": 1018,
                        "sessionDate": "2025-11-01",
                        "status": "COMPLETED",
                        "questionCount": 4,
                        "createdAt": "2025-11-01T11:00:00",
                        "completedAt": "2025-11-01T11:15:00",
                        "depressionScore": 71.0,
                        "shortSummary": "새로운 시작"
                    }
                ],
                "totalPages": 1,
                "totalElements": 18
            },
            "message": null
        }
        """.trimIndent()
    }

    // 다이어리 상세 Mock
    private fun mockDiaryDetail(): String {
        return """
        {
            "success": true,
            "data": {
                "sessionId": $MOCK_SESSION_ID,
                "sessionDate": "2025-11-18",
                "status": "COMPLETED",
                "conversations": [
                    {
                        "questionNumber": 1,
                        "questionText": "오늘 무슨 일 있었어?",
                        "source": "AI",
                        "answerText": "오늘 프로젝트 발표가 있었어요",
                        "answeredAt": "2025-11-18T09:31:00"
                    },
                    {
                        "questionNumber": 2,
                        "questionText": "헐.. 혹시 그 일 때문에 지금 많이 힘들어?",
                        "source": "AI",
                        "answerText": "네, 조금 긴장되고 힘들었어요",
                        "answeredAt": "2025-11-18T09:33:00"
                    },
                    {
                        "questionNumber": 3,
                        "questionText": "그치만 그동안 넌 항상 잘해왔잖아. 이번에도 잘할 수 있을거야",
                        "source": "AI",
                        "answerText": "그렇죠, 열심히 준비했으니 괜찮을 거예요",
                        "answeredAt": "2025-11-18T09:35:00"
                    },
                    {
                        "questionNumber": 4,
                        "questionText": "별 말씀을",
                        "source": "AI",
                        "answerText": "감사합니다!",
                        "answeredAt": "2025-11-18T09:36:00"
                    }
                ],
                "emotions": {
                    "joy": 0.25,
                    "embarrassment": 0.10,
                    "anger": 0.15,
                    "anxiety": 0.20,
                    "hurt": 0.15,
                    "sadness": 0.15
                },
                "depressionScore": 72.0,
                "shortSummary": "오늘은 힘든 일이 있었지만, 잘 극복해냈어요.",
                "longSummary": "오늘 하루는 어려운 상황이 있었지만, 그동안 쌓아온 경험과 노력으로 잘 헤쳐나갔습니다. 힘든 순간에도 긍정적인 마음을 유지하려 노력한 모습이 인상적이었어요.",
                "emotionalAdvice": "힘든 시기를 잘 견뎌내고 있어요. 스스로를 격려하고 충분한 휴식을 취하는 것도 중요합니다.",
                "createdAt": "2025-11-18T09:30:00",
                "completedAt": "2025-11-18T09:45:00"
            },
            "message": null
        }
        """.trimIndent()
    }

    // 🎯 오늘 점수 존재 여부 Mock
    private fun mockRiskTodayExists(): String {
        return """
        {
            "success": true,
            "data": {
                "exists": $isDiaryCompletedToday
            },
            "message": "오늘의 점수 존재 여부 조회 성공"
        }
        """.trimIndent()
    }

    // 🎯 오늘 점수 상세 Mock
    private fun mockRiskToday(): String {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA)
            .format(java.util.Date())

        return """
        {
            "success": true,
            "data": {
                "id": 1,
                "scoreDate": "$today",
                "riskScore": 32.0,
                "diaryComponent": 32.0,
                "measurementComponent": 0.0,
                "sleepComponent": null,
                "measurementCount": 0,
                "anomalyCount": 0
            },
            "message": "오늘의 점수 조회 성공"
        }
        """.trimIndent()
    }
}