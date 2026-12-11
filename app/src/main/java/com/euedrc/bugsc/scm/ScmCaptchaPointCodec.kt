package com.euedrc.bugsc.scm

import com.euedrc.bugsc.data.AppCaptchaPoint

/** AJ-Captcha 的坐标解析器要求对象之间不能包含空格。 */
object ScmCaptchaPointCodec {
    fun encode(points: List<AppCaptchaPoint>): String =
        points.joinToString(separator = ",", prefix = "[", postfix = "]") {
            "{\"x\":${it.x},\"y\":${it.y}}"
        }
}
