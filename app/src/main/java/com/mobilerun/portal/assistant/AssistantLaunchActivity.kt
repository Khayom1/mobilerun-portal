package com.mobilerun.portal.assistant

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import com.mobilerun.portal.R
import com.mobilerun.portal.skydive.SkydiveStartActivity

/** A system gesture or a locally matched phrase opens a prompt, not a capture service. */
class AssistantLaunchActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.assistant_name)
        setFinishOnTouchOutside(true)
        setContentView(R.layout.activity_assistant_launch)
        // Never consume calling-app assist context, supplied extras, or a forwarded Intent.
        findViewById<Button>(R.id.assistant_cancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.assistant_continue).setOnClickListener {
            startActivity(Intent(this, SkydiveStartActivity::class.java))
            finish()
        }
    }
}
