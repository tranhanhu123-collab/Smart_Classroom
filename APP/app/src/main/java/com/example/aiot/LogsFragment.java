package com.example.aiot;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.aiot.databinding.FragmentLogsBinding;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class LogsFragment extends Fragment {

    private FragmentLogsBinding b;
    private LogsAdapter adapter;
    private FirebaseManager firebase;

    private Query logsQuery;
    private ValueEventListener logsListener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        b = FragmentLogsBinding.inflate(inflater, container, false);

        firebase = new FirebaseManager();
        adapter = new LogsAdapter();

        b.rv.setLayoutManager(new LinearLayoutManager(getContext()));
        b.rv.setAdapter(adapter);

        b.swipe.setOnRefreshListener(this::reloadLogs);

        return b.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        reloadLogs();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (logsQuery != null && logsListener != null) {
            logsQuery.removeEventListener(logsListener);
        }
        logsListener = null;
    }

    private void reloadLogs() {
        if (b == null) return;

        b.swipe.setRefreshing(true);

        if (logsQuery != null && logsListener != null) {
            logsQuery.removeEventListener(logsListener);
        }

        logsQuery = firebase.logsQuery(100);
        logsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (b == null) return;

                List<LogItem> items = new ArrayList<>();

                for (DataSnapshot child : snapshot.getChildren()) {
                    long time = FirebaseManager.readLong(child, "time");
                    String message = FirebaseManager.readString(child, "message");

                    String timeText;
                    if (time > 0) {
                        timeText = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                                .format(new Date(time));
                    } else {
                        timeText = "--";
                    }

                    if (message == null || message.trim().isEmpty()) {
                        message = "(empty)";
                    }

                    items.add(new LogItem(timeText, message));
                }

                Collections.reverse(items);
                adapter.setItems(items);
                b.swipe.setRefreshing(false);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                if (b == null) return;
                b.swipe.setRefreshing(false);
                Toast.makeText(getContext(), "Lỗi tải logs: " + error.getMessage(), Toast.LENGTH_SHORT).show();
            }
        };

        logsQuery.addValueEventListener(logsListener);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        b = null;
    }
}